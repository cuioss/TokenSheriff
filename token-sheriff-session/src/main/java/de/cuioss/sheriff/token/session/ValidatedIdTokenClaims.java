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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The projection {@link SessionInfoClaimSource#validated} hands out ({@code SESSION-10}): the session's ID
 * token validated through the client engine's bridge and read through
 * {@link TokenValidator#getRawClaims}, with the ID tokens the validator refused as expired remembered by
 * their SHA-256 digest so that each is validated — and reported by the validator — once, apart from calls
 * that overlap its first refusal.
 * <p>
 * Only an expiry is remembered: it is final, so the remembered answer cannot be wrong later. A token refused
 * for another reason — a key that is not published at the moment, for one — is validated again on the next
 * call. No claim and no token is kept. The memory is bounded: at the bound the digest added first is
 * dropped, and its token is validated once more when it is seen again.
 * <p>
 * No lock is held while a token is validated, because a validation can load keys over the network. Calls for
 * one token that run at the same moment, before the first of them has remembered the refusal, therefore
 * each validate it.
 * <p>
 * The class is thread-safe.
 */
final class ValidatedIdTokenClaims implements SessionInfoClaimSource {

    /** How many expired ID tokens are remembered. */
    static final int REMEMBERED_EXPIRED_TOKENS = 10_000;

    private final TokenValidator tokenValidator;
    private final IdTokenValidationBridge idTokenValidationBridge;

    private final Set<String> expiredDigests = Collections.newSetFromMap(new LinkedHashMap<>() {

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > REMEMBERED_EXPIRED_TOKENS;
        }
    });

    ValidatedIdTokenClaims(TokenValidator tokenValidator, IdTokenValidationBridge idTokenValidationBridge) {
        this.tokenValidator = tokenValidator;
        this.idTokenValidationBridge = idTokenValidationBridge;
    }

    @Override
    public Map<String, Object> claims(String idToken) {
        String digest = digest(idToken);
        if (isRememberedExpired(digest)) {
            throw new TokenValidationException(EventType.TOKEN_EXPIRED, "ID token was refused as expired before");
        }
        try {
            return tokenValidator.getRawClaims(idTokenValidationBridge.validateRefreshedIdToken(idToken));
        } catch (TokenValidationException e) {
            if (e.getEventType() == EventType.TOKEN_EXPIRED) {
                rememberExpired(digest);
            }
            throw e;
        }
    }

    private synchronized boolean isRememberedExpired(String digest) {
        return expiredDigests.contains(digest);
    }

    private synchronized void rememberExpired(String digest) {
        expiredDigests.add(digest);
    }

    private static String digest(String idToken) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(idToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
