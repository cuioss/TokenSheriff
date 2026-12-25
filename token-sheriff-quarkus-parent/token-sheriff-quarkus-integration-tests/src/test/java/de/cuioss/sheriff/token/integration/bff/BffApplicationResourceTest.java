package de.cuioss.sheriff.token.integration.bff;

import de.cuioss.sheriff.token.bff.quarkus.BffIdentityProvider;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The limit of the step-up example of the integrator's guide, at its edge. The extension compares whole seconds, so
 * an action that counts fractions would refuse a session the step-up finds recent enough, and the browser would be
 * sent back and forth.
 */
@DisplayName("Step-up requirement of the test application")
class BffApplicationResourceTest {

    @ParameterizedTest(name = "{0} seconds")
    @CsvSource({"9, 200", "10, 200", "11, 403"})
    @DisplayName("Should compare the age of the authentication in whole seconds")
    void shouldCompareWholeSeconds(int age, int status) {
        long second;
        int answered;
        do {
            // Asked again when the second changed meanwhile, which changes the age
            second = Instant.now().getEpochSecond();
            answered = answerFor(Instant.ofEpochSecond(second - age));
        } while (Instant.now().getEpochSecond() != second);

        assertEquals(status, answered);
    }

    private static int answerFor(Instant authTime) {
        var identity = QuarkusSecurityIdentity.builder().setPrincipal(new QuarkusPrincipal("bff-user"))
                .addAttribute(BffIdentityProvider.AUTH_TIME, authTime).build();
        var resource = new BffApplicationResource(identity, (challenge, pendingAction) -> "/auth/step-up");
        try (var answer = resource.sensitive()) {
            return answer.getStatus();
        }
    }
}
