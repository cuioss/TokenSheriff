/*
 * Copyright © 2025-present CUI-OpenSource-Software (info@cuioss.de)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.cuioss.sheriff.token.session.external;

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.session.PersistOutcome;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import org.jspecify.annotations.Nullable;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A {@link SessionCookieBinding} written outside the session module, against its published types only: a
 * binding that seals the session into the cookie and keeps nothing else. Its whole state is one AES-GCM key.
 * The record, the tokens, the deadline and the session's reference travel in the cookie value, encrypted and
 * authenticated.
 * <p>
 * What follows from holding no store: there is no index by subject or {@code sid}, so the binding cannot end
 * a session on behalf of the identity provider; a re-issue cannot retire the value an earlier cookie carried,
 * and an end removes nothing — the caller's clearing cookie is the end; and a write cannot observe that the
 * session ended elsewhere. What it unseals at resolve time it attaches to the snapshot, and reads it back
 * through {@link ResolvedSession#bindingState} when the snapshot returns as the basis of a write or of a
 * token read.
 * <p>
 * The fixture seals bearer bundles only and knows one deadline; a production binding adds key rotation, the
 * sender-constraint binding and an idle deadline.
 */
final class SealedCookieBindingFixture implements SessionCookieBinding {

    static final String NAME = "__Host-sealed-session";
    private static final String ATTRIBUTES = "; Path=/; Secure; HttpOnly; SameSite=Lax";
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final Object snapshotOwner = new Object();
    private final SecureRandom secureRandom = new SecureRandom();
    private final SecretKey key;
    private final Clock clock;
    private final Duration lifetime;

    SealedCookieBindingFixture(Clock clock, Duration lifetime) {
        this.clock = clock;
        this.lifetime = lifetime;
        try {
            KeyGenerator generator = KeyGenerator.getInstance("AES");
            generator.init(256);
            this.key = generator.generateKey();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES is not available", e);
        }
    }

    @Override
    public Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord,
            StoredToken tokens) {
        return Optional.of(bound(new Sealed(sessionRecord, tokens, clock.instant().plus(lifetime),
                secureRandom.nextLong())));
    }

    @Override
    public Optional<ResolvedSession> resolve(@Nullable String cookieHeader) {
        return unsealLive(cookieHeader).map(this::snapshot);
    }

    @Override
    public List<String> recordAccess(@Nullable String cookieHeader) {
        return List.of();
    }

    @Override
    public PersistResult persist(ResolvedSession basis, SessionRecord replacement) {
        Sealed held = stateOf(basis);
        requireSameIdentity(held, replacement);
        if (isExpired(held)) {
            return new PersistResult(PersistOutcome.GONE, List.of());
        }
        return new PersistResult(PersistOutcome.WRITTEN,
                bound(new Sealed(replacement, held.tokens(), held.deadline(), held.reference())).setCookieHeaders());
    }

    @Override
    public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement, StoredToken tokens) {
        Sealed held = stateOf(basis);
        requireSameIdentity(held, replacement);
        if (isExpired(held)) {
            return Optional.empty();
        }
        BoundSession reissued = bound(new Sealed(replacement, tokens, held.deadline(), held.reference()));
        return Optional.of(new BoundSession(reissued.session(), reissued.setCookieHeaders(),
                isSameGrant(held.tokens(), tokens) ? null : held.tokens()));
    }

    /** The rule of {@code TokenLifecycleManager.store}: the same refresh token or, without one, access token. */
    private static boolean isSameGrant(StoredToken held, StoredToken stored) {
        return Objects.equals(held.refreshToken(), stored.refreshToken())
                && (stored.refreshToken() != null || held.accessToken().equals(stored.accessToken()));
    }

    @Override
    public Optional<StoredToken> tokens(ResolvedSession session) {
        Sealed held = stateOf(session);
        return isExpired(held) ? Optional.empty() : Optional.of(held.tokens());
    }

    @Override
    public Optional<StoredToken> end(@Nullable String cookieHeader) {
        return unsealLive(cookieHeader).map(Sealed::tokens);
    }

    @Override
    public int endAll(LogoutSessionSelector selector) {
        return 0;
    }

    @Override
    public IdpTermination idpTermination() {
        return IdpTermination.UNSUPPORTED;
    }

    @Override
    public List<String> clearingSetCookieHeaders() {
        return List.of(NAME + "=; Max-Age=0" + ATTRIBUTES);
    }

    /** A session keeps its issuer and subject: a replacement that changes either is refused. */
    private static void requireSameIdentity(Sealed held, SessionRecord replacement) {
        SessionRecord current = held.sessionRecord();
        if (!current.iss().equals(replacement.iss()) || !current.sub().equals(replacement.sub())) {
            throw new IllegalArgumentException("the replacement names another issuer or subject");
        }
    }

    private boolean isExpired(Sealed sealed) {
        return !clock.instant().isBefore(sealed.deadline());
    }

    private BoundSession bound(Sealed sealed) {
        return new BoundSession(snapshot(sealed), List.of(NAME + "=" + seal(sealed) + "; Max-Age="
                + Duration.between(clock.instant(), sealed.deadline()).toSeconds() + ATTRIBUTES));
    }

    private ResolvedSession snapshot(Sealed sealed) {
        return ResolvedSession.of(sealed.sessionRecord(), sealed.deadline(), sealed.deadline(), snapshotOwner,
                sealed.reference(), sealed);
    }

    /** What this binding unsealed for one of its own snapshots; another binding's snapshot is refused. */
    private Sealed stateOf(ResolvedSession snapshot) {
        return snapshot.bindingState(snapshotOwner, Sealed.class)
                .orElseThrow(() -> new IllegalArgumentException("the session was resolved by another binding"));
    }

    private Optional<Sealed> unsealLive(@Nullable String cookieHeader) {
        if (cookieHeader == null || !cookieHeader.startsWith(NAME + "=")) {
            return Optional.empty();
        }
        return unseal(cookieHeader.substring(NAME.length() + 1)).filter(sealed -> !isExpired(sealed));
    }

    private String seal(Sealed sealed) {
        try {
            byte[] nonce = new byte[NONCE_LENGTH];
            secureRandom.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            byte[] sealedBytes = cipher.doFinal(encode(sealed));
            byte[] value = Arrays.copyOf(nonce, NONCE_LENGTH + sealedBytes.length);
            System.arraycopy(sealedBytes, 0, value, NONCE_LENGTH, sealedBytes.length);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("the session could not be sealed", e);
        }
    }

    /** The state a cookie value carries; none for a value this binding's key did not seal. */
    private Optional<Sealed> unseal(String cookieValue) {
        try {
            byte[] value = Base64.getUrlDecoder().decode(cookieValue);
            if (value.length <= NONCE_LENGTH) {
                return Optional.empty();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, value, 0, NONCE_LENGTH));
            return Optional.of(decode(cipher.doFinal(value, NONCE_LENGTH, value.length - NONCE_LENGTH)));
        } catch (GeneralSecurityException | IOException | IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static byte[] encode(Sealed sealed) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            SessionRecord sessionRecord = sealed.sessionRecord();
            StoredToken tokens = sealed.tokens();
            if (tokens.constraintBinding() != null) {
                throw new IllegalArgumentException("this fixture seals bearer bundles only");
            }
            out.writeLong(sealed.reference());
            out.writeLong(sealed.deadline().getEpochSecond());
            out.writeUTF(sessionRecord.iss());
            out.writeUTF(sessionRecord.sub());
            writeOptional(out, sessionRecord.sid());
            writeOptional(out, sessionRecord.acr());
            writeList(out, sessionRecord.amr());
            writeOptional(out, sessionRecord.authTime() == null ? null
                    : Long.toString(sessionRecord.authTime().getEpochSecond()));
            writeList(out, sessionRecord.groups());
            out.writeUTF(tokens.accessToken());
            writeOptional(out, tokens.refreshToken());
            writeOptional(out, tokens.idToken());
            writeOptional(out, tokens.expiresAt() == null ? null : Long.toString(tokens.expiresAt().getEpochSecond()));
            writeOptional(out, tokens.subject());
            // A resource indicator holds no whitespace, so the list travels as one value; absent stays absent
            writeOptional(out, tokens.resources() == null ? null : String.join(" ", tokens.resources()));
        }
        return bytes.toByteArray();
    }

    private static Sealed decode(byte[] plain) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(plain))) {
            long reference = in.readLong();
            Instant deadline = Instant.ofEpochSecond(in.readLong());
            SessionRecord.SessionRecordBuilder sessionRecord = SessionRecord.builder().iss(in.readUTF())
                    .sub(in.readUTF()).sid(readOptional(in)).acr(readOptional(in)).amr(readList(in));
            String authTime = readOptional(in);
            sessionRecord.authTime(authTime == null ? null : Instant.ofEpochSecond(Long.parseLong(authTime)))
                    .groups(readList(in));
            String accessToken = in.readUTF();
            String refreshToken = readOptional(in);
            String idToken = readOptional(in);
            String expiresAt = readOptional(in);
            String subject = readOptional(in);
            String resources = readOptional(in);
            return new Sealed(sessionRecord.build(), new StoredToken(accessToken, refreshToken, idToken, null,
                    expiresAt == null ? null : Instant.ofEpochSecond(Long.parseLong(expiresAt)), subject, resourcesOf(resources)), deadline,
                    reference);
        }
    }

    private static @Nullable List<String> resourcesOf(@Nullable String joined) {
        if (joined == null) {
            return null;
        }
        return joined.isEmpty() ? List.of() : List.of(joined.split(" "));
    }

    private static void writeOptional(DataOutputStream out, @Nullable String value) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) {
            out.writeUTF(value);
        }
    }

    @Nullable
    private static String readOptional(DataInputStream in) throws IOException {
        return in.readBoolean() ? in.readUTF() : null;
    }

    private static void writeList(DataOutputStream out, List<String> values) throws IOException {
        out.writeInt(values.size());
        for (String value : values) {
            out.writeUTF(value);
        }
    }

    private static List<String> readList(DataInputStream in) throws IOException {
        int size = in.readInt();
        List<String> values = new ArrayList<>(size);
        for (int index = 0;index < size;index++) {
            values.add(in.readUTF());
        }
        return values;
    }

    /** What a cookie value carries, and what this binding attaches to the snapshot it builds from it. */
    private record Sealed(SessionRecord sessionRecord, StoredToken tokens, Instant deadline, long reference) {

        @Override
        public String toString() {
            return "Sealed[values redacted]";
        }
    }
}
