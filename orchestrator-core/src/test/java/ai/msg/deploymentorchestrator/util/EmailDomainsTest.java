package ai.msg.deploymentorchestrator.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class EmailDomainsTest {

    private static final List<String> NETOMI = List.of("netomi.com");

    @Test
    void allowsAnAddressOnTheConfiguredDomain() {
        assertTrue(EmailDomains.isAllowed("sahil.goyal@netomi.com", NETOMI));
    }

    @Test
    void ignoresCaseAndSurroundingWhitespace() {
        assertTrue(EmailDomains.isAllowed("  Sahil.Goyal@NETOMI.com  ", NETOMI));
        assertTrue(EmailDomains.isAllowed("sahil@netomi.com", List.of(" NetomI.Com ")));
    }

    @Test
    void rejectsAnotherDomain() {
        assertFalse(EmailDomains.isAllowed("someone@gmail.com", NETOMI));
    }

    @Test
    void rejectsALookalikeSuffix() {
        // Matching on "ends with netomi.com" would let both of these through.
        assertFalse(EmailDomains.isAllowed("someone@notnetomi.com", NETOMI));
        assertFalse(EmailDomains.isAllowed("someone@netomi.com.evil.io", NETOMI));
    }

    @Test
    void rejectsAddressesWithNoUsableDomain() {
        assertFalse(EmailDomains.isAllowed("netomi.com", NETOMI));
        assertFalse(EmailDomains.isAllowed("@netomi.com", NETOMI));
        assertFalse(EmailDomains.isAllowed("a@b@netomi.com", NETOMI));
        assertFalse(EmailDomains.isAllowed("", NETOMI));
        assertFalse(EmailDomains.isAllowed(null, NETOMI));
    }

    @Test
    void anEmptyAllowListMeansNoRestriction() {
        // Deliberate: leaving orchestrator.auth.allowed-domains unset makes the app_user list the
        // only gate, and that has to keep working.
        assertTrue(EmailDomains.isAllowed("someone@gmail.com", List.of()));
        assertTrue(EmailDomains.isAllowed("someone@gmail.com", null));
    }

    @Test
    void honoursAnyOfSeveralConfiguredDomains() {
        assertTrue(EmailDomains.isAllowed("someone@netomi.ai", List.of("netomi.com", "netomi.ai")));
    }
}
