package ai.msg.deploymentorchestrator.util;

import java.util.List;
import java.util.Locale;


/**
 * The allowed-domain rule, in one place.
 *
 * Two gates need it and they must agree: sign-in rejects a token from an outside domain, and
 * granting access rejects an outside address up front. If they drifted apart a release manager
 * could add a row that its owner can never use, and the failure would only surface at their
 * first login attempt.
 */
public final class EmailDomains {

    private EmailDomains() {
    }

    /** An empty or unset allow-list means "no domain restriction", which is a deliberate choice. */
    public static boolean isAllowed(String email, List<String> allowedDomains) {
        if (allowedDomains == null || allowedDomains.isEmpty()) return true;

        String domain = domainOf(email);
        if (domain.isBlank()) return false;

        return allowedDomains.stream()
                .filter(candidate -> candidate != null && !candidate.isBlank())
                .anyMatch(candidate -> candidate.trim().equalsIgnoreCase(domain));
    }

    /** Blank when the address has no single unambiguous domain part. */
    public static String domainOf(String email) {
        if (email == null) return "";
        String trimmed = email.trim().toLowerCase(Locale.ROOT);
        int at = trimmed.indexOf('@');
        // A missing '@', a leading '@' or a second one all mean this is not an address we can
        // judge, so it fails the check rather than matching on a half-parsed domain.
        if (at <= 0 || at != trimmed.lastIndexOf('@')) return "";
        return trimmed.substring(at + 1);
    }
}
