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
package de.cuioss.sheriff.token.session.internal;

import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySubject;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.internal.InMemorySessionStore.IndexKey;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The back-channel logouts of the last minutes ({@code SESSION-6}). A logout that arrives while a login of the
 * same provider session is being completed finds no session to end; the login asks here before it creates one.
 * <p>
 * A logout by {@code sid} names a provider session that has ended for good, so it refuses every later login into
 * it. A logout by {@code sub} ends the logins made so far and none made afterwards: it refuses a login whose
 * {@code auth_time} is not later than the logout. The instant of the logout is read from this host's clock and
 * {@code auth_time} from the provider's, so the two are told apart only as exactly as the clocks agree. A login
 * without {@code auth_time} cannot be told apart and is not refused. A logout by {@code sid} that names the subject
 * too is applied the same way to a login without a {@code sid}, which may come from the session it ended.
 * <p>
 * An entry leaves only when its time is over: dropping a live one would let another user's login survive its
 * logout ({@code ADR-0034}). The memory needs no bound of its own. Only an accepted logout token adds an entry,
 * and the replay guard of the validator bounds how many tokens are accepted in a time.
 * <p>
 * Not thread-safe: every call is made under the monitor of the {@link InMemorySessionStore}.
 */
final class RecentLogouts {

    private final Duration memory;

    /** The instant of the logout of each provider session, oldest logout first. */
    private final Map<IndexKey, Instant> bySid = new LinkedHashMap<>();

    /** The instant of the latest logout of each subject, oldest logout first. */
    private final Map<IndexKey, Instant> bySub = new LinkedHashMap<>();

    /** The instant of the latest logout by {@code sid} that named each subject, oldest logout first. */
    private final Map<IndexKey, Instant> subOfSid = new LinkedHashMap<>();

    /** @param memory for how long a logout is remembered */
    RecentLogouts(Duration memory) {
        this.memory = memory;
    }

    void remember(LogoutSessionSelector selector, Instant now) {
        switch (selector) {
            case BySession(String issuer, String sessionId, String subject) -> {
                remember(bySid, new IndexKey(issuer, sessionId), now);
                if (subject != null) {
                    remember(subOfSid, new IndexKey(issuer, subject), now);
                }
            }
            case BySubject(String issuer, String subject) -> remember(bySub, new IndexKey(issuer, subject), now);
        }
    }

    /** Remembers {@code now}, or the later instant already remembered: callers read the clock before they get here. */
    private void remember(Map<IndexKey, Instant> logouts, IndexKey key, Instant now) {
        Instant known = logouts.remove(key);
        Iterator<Instant> oldestFirst = logouts.values().iterator();
        boolean dropping = true;
        while (dropping && oldestFirst.hasNext()) {
            dropping = !isRecent(oldestFirst.next(), now);
            if (dropping) {
                oldestFirst.remove();
            }
        }
        logouts.put(key, known != null && known.isAfter(now) && isRecent(known, now) ? known : now);
    }

    /** Whether a logout has ended the provider session or the login {@code sessionRecord} comes from. */
    boolean hasEnded(SessionRecord sessionRecord, Instant now) {
        if (hasEndedProviderSession(sessionRecord, now)) {
            return true;
        }
        IndexKey subject = IndexKey.subject(sessionRecord);
        Instant authTime = sessionRecord.authTime();
        return endedAfter(authTime, bySub.get(subject), now)
                || sessionRecord.sid() == null && endedAfter(authTime, subOfSid.get(subject), now);
    }

    private boolean endedAfter(@Nullable Instant authTime, @Nullable Instant logout, Instant now) {
        return logout != null && isRecent(logout, now) && authTime != null && !authTime.isAfter(logout);
    }

    /** Whether a logout has named the {@code sid} of {@code sessionRecord}. */
    boolean hasEndedProviderSession(SessionRecord sessionRecord, Instant now) {
        String sid = sessionRecord.sid();
        if (sid == null) {
            return false;
        }
        Instant logout = bySid.get(new IndexKey(sessionRecord.iss(), sid));
        return logout != null && isRecent(logout, now);
    }

    /** How many entries are held, by {@code sid} and by {@code sub} together. */
    int size() {
        return bySid.size() + bySub.size() + subOfSid.size();
    }

    /** A logout recorded while the clock ran far ahead counts as old once the clock is corrected. */
    private boolean isRecent(Instant logout, Instant now) {
        return Duration.between(logout, now).abs().compareTo(memory) < 0;
    }
}
