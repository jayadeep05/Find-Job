package com.rajesh.emailsystem.service;

import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.model.RecruiterContact;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class EmailParserService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]+\\.[a-zA-Z]{2,}");

    private static final Set<String> GENERIC_PREFIXES = Set.of(
            "hr", "careers", "career", "jobs", "itjobs", "recruiter", "recruiters",
            "recruitment", "hiring", "info", "contact", "cfo", "resume", "resumes",
            "talent", "cv", "admin", "support", "team", "connect", "manager"
    );

    private static final Set<String> FREE_MAIL_DOMAINS = Set.of(
            "gmail.com", "outlook.com", "hotmail.com", "yahoo.com", "yahoo.co.in",
            "yahoo.in", "icloud.com", "live.com", "proton.me", "protonmail.com", "rediffmail.com"
    );

    private static final List<String> MULTI_PART_TLDS = List.of(
            ".co.in", ".co.uk", ".co.za", ".co.id", ".com.au", ".com.mx",
            ".com.sg", ".com.vn", ".com.mm", ".org.in", ".net.in", ".ac.in", ".org.uk"
    );

    private static final Set<String> STRIPPABLE_SUBDOMAINS = Set.of(
            "corp", "in", "us", "uk", "gds", "hr", "mail", "careers", "jobs"
    );

    private static final Set<String> NON_EMAIL_TLDS = Set.of(
            "png", "jpg", "jpeg", "gif", "svg", "webp", "bmp", "ico",
            "pdf", "doc", "docx", "xls", "xlsx", "csv", "txt", "zip",
            "css", "js", "ts", "html", "json", "xml"
    );

    private static final Map<String, String> DOMAIN_TYPO_SUGGESTIONS = Map.ofEntries(
            Map.entry("gmai.com", "gmail.com"),
            Map.entry("gmial.com", "gmail.com"),
            Map.entry("gamil.com", "gmail.com"),
            Map.entry("gnail.com", "gmail.com"),
            Map.entry("gmail.co", "gmail.com"),
            Map.entry("gmail.cm", "gmail.com"),
            Map.entry("gmail.con", "gmail.com"),
            Map.entry("outlok.com", "outlook.com"),
            Map.entry("outllok.com", "outlook.com"),
            Map.entry("outlook.cm", "outlook.com"),
            Map.entry("hotnail.com", "hotmail.com"),
            Map.entry("hotmial.com", "hotmail.com"),
            Map.entry("yaho.com", "yahoo.com"),
            Map.entry("yhoo.com", "yahoo.com"),
            Map.entry("yahoo.cm", "yahoo.com"),
            Map.entry("protonmal.com", "protonmail.com"),
            Map.entry("iclod.com", "icloud.com"),
            Map.entry("redifmail.com", "rediffmail.com")
    );

    /**
     * Returns a suggested corrected email if the domain matches a known typo, or null otherwise.
     */
    public String suggestTypoFix(String email) {
        if (email == null || !email.contains("@")) {
            return null;
        }
        int atIdx = email.lastIndexOf('@');
        String local = email.substring(0, atIdx).trim();
        String domain = email.substring(atIdx + 1).trim().toLowerCase(Locale.ROOT);
        String fixed = DOMAIN_TYPO_SUGGESTIONS.get(domain);
        if (fixed != null) {
            return local + "@" + fixed;
        }
        if (domain.endsWith(".con") || domain.endsWith(".cpm") || domain.endsWith(".cmo")) {
            return local + "@" + domain.substring(0, domain.length() - 3) + "com";
        }
        return null;
    }

    private final Set<String> alwaysBlockedRules;

    public EmailParserService() {
        this("");
    }

    @Autowired
    public EmailParserService(@Value("${app.mail.always-blocked-domains:}") String alwaysBlockedDomainsCsv) {
        this.alwaysBlockedRules = parseRules(alwaysBlockedDomainsCsv);
    }

    private static Set<String> parseRules(String csv) {
        if (csv == null || csv.isBlank()) {
            return Set.of();
        }
        Set<String> parsed = new LinkedHashSet<>();
        for (String raw : csv.split("[,;\\s]+")) {
            String rule = raw.trim().toLowerCase(Locale.ROOT);
            if (!rule.isEmpty()) {
                parsed.add(rule);
            }
        }
        return Set.copyOf(parsed);
    }

    /**
     * Extracts unique valid email addresses from arbitrary raw text (comma, newline, or space separated).
     */
    public List<String> extractUniqueEmails(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return List.of();
        }
        Map<String, String> uniqueLowerToOriginal = new LinkedHashMap<>();
        Matcher matcher = EMAIL_PATTERN.matcher(rawText);
        while (matcher.find()) {
            String candidate = matcher.group().trim();
            while (candidate.endsWith(".") || candidate.endsWith(",")) {
                candidate = candidate.substring(0, candidate.length() - 1);
            }
            if (!isPlausibleEmail(candidate)) {
                continue;
            }
            String lower = candidate.toLowerCase(Locale.ROOT);
            uniqueLowerToOriginal.putIfAbsent(lower, candidate);
        }
        return new ArrayList<>(uniqueLowerToOriginal.values());
    }

    public boolean isPlausibleEmail(String candidate) {
        if (candidate == null || candidate.length() < 6 || candidate.length() > 254) {
            return false;
        }
        int atIdx = candidate.lastIndexOf('@');
        if (atIdx <= 0 || atIdx == candidate.length() - 1) {
            return false;
        }
        String domain = candidate.substring(atIdx + 1).toLowerCase(Locale.ROOT);
        int lastDot = domain.lastIndexOf('.');
        if (lastDot <= 0 || lastDot == domain.length() - 1) {
            return false;
        }
        if (domain.startsWith("-") || domain.endsWith("-") || domain.contains("..")) {
            return false;
        }
        String tld = domain.substring(lastDot + 1);
        return !NON_EMAIL_TLDS.contains(tld);
    }

    /**
     * Returns true if the recipient matches any configured always-blocked domain
     * or any rule in blockedDomainsCsv (exact domain, subdomain, or exact email).
     */
    public boolean isBlockedEmail(String email, String blockedDomainsCsv) {
        if (email == null || email.isBlank()) {
            return true;
        }
        String lower = email.trim().toLowerCase(Locale.ROOT);
        int atIndex = lower.lastIndexOf('@');
        if (atIndex < 0 || atIndex == lower.length() - 1) {
            return true;
        }
        String domainPart = lower.substring(atIndex + 1);

        if (matchesAnyRule(lower, domainPart, alwaysBlockedRules)) {
            return true;
        }

        if (blockedDomainsCsv == null || blockedDomainsCsv.isBlank()) {
            return false;
        }

        return matchesAnyRule(lower, domainPart, parseRules(blockedDomainsCsv));
    }

    private boolean matchesAnyRule(String lowerEmail, String domainPart, Set<String> rules) {
        for (String rule : rules) {
            if (rule.contains("@") && !rule.startsWith("@")) {
                if (lowerEmail.equals(rule)) {
                    return true;
                }
            } else {
                String cleanDomain = rule.startsWith("@") ? rule.substring(1) : rule;
                if (!cleanDomain.isEmpty()
                        && (domainPart.equals(cleanDomain) || domainPart.endsWith("." + cleanDomain))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Checks blockedDomainsCsv plus the user's configured currentCompanyDomain and currentCompany.
     */
    public boolean isBlockedEmail(String email, String blockedDomainsCsv, AppUser user) {
        String userDomain = user != null ? user.getCurrentCompanyDomain() : null;
        String combined = combineCsv(blockedDomainsCsv, userDomain);
        if (isBlockedEmail(email, combined)) {
            return true;
        }
        if (user == null || user.getCurrentCompany() == null || user.getCurrentCompany().isBlank()) {
            return false;
        }
        String lower = email.trim().toLowerCase(Locale.ROOT);
        int atIdx = lower.lastIndexOf('@');
        if (atIdx < 0 || atIdx == lower.length() - 1) {
            return true;
        }
        String domainPart = lower.substring(atIdx + 1);
        if (FREE_MAIL_DOMAINS.contains(domainPart)) {
            return false;
        }
        String normalizedCompany = user.getCurrentCompany().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (normalizedCompany.length() < 4) {
            return false;
        }
        String normalizedBrand = stripDomainSuffix(domainPart).replaceAll("[^a-z0-9]", "");
        return normalizedBrand.equals(normalizedCompany) || domainPart.contains(normalizedCompany + ".");
    }

    public String combineCsv(String first, String second) {
        String a = first != null ? first.trim() : "";
        String b = second != null ? second.trim() : "";
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + ", " + b;
    }

    /**
     * Builds a RecruiterContact with auto-inferred firstName and companyName from the email address.
     */
    public RecruiterContact buildContactFromEmail(String email) {
        RecruiterContact contact = new RecruiterContact();
        contact.setEmail(email.trim());
        contact.setFirstName(inferFirstName(email));
        contact.setCompanyName(inferCompanyName(email));
        return contact;
    }

    public String inferFirstName(String email) {
        if (email == null || !email.contains("@")) {
            return "Hiring Team";
        }
        String local = email.substring(0, email.indexOf('@')).trim();
        if (local.isEmpty()) {
            return "Hiring Team";
        }

        int plusIdx = local.indexOf('+');
        if (plusIdx > 0) {
            local = local.substring(0, plusIdx);
        }

        String lowerLocal = local.toLowerCase(Locale.ROOT);

        if (lowerLocal.startsWith("hr.") || lowerLocal.startsWith("hr_") || lowerLocal.startsWith("hr-")) {
            String rest = local.substring(3);
            if (!rest.isBlank() && !isGenericToken(rest)) {
                return cleanNameToken(rest);
            }
            return "Hiring Team";
        }

        if (lowerLocal.startsWith("resumes.") || lowerLocal.startsWith("careers.")) {
            return "Hiring Team";
        }

        String[] parts = local.split("[._\\-]+");
        for (String part : parts) {
            String strippedDigits = part.replaceAll("\\d+$", "");
            if (strippedDigits.length() < 2) {
                continue;
            }
            String lowerPart = strippedDigits.toLowerCase(Locale.ROOT);
            if (GENERIC_PREFIXES.contains(lowerPart)
                    || lowerPart.contains("recruit")
                    || lowerPart.contains("career")
                    || lowerPart.contains("hire")
                    || lowerPart.contains("hiring")
                    || lowerPart.contains("resume")
                    || lowerPart.contains("talent")
                    || lowerPart.contains("jobs")) {
                return "Hiring Team";
            }
            return cleanNameToken(strippedDigits);
        }

        return "Hiring Team";
    }

    /**
     * Extracts company name between '@' and domain suffix (.com, .in, .net, .co.in, etc.).
     */
    public String inferCompanyName(String email) {
        if (email == null || !email.contains("@")) {
            return "";
        }
        String domain = email.substring(email.indexOf('@') + 1).trim().toLowerCase(Locale.ROOT);
        if (domain.isEmpty() || FREE_MAIL_DOMAINS.contains(domain)) {
            return "";
        }

        String withoutTld = stripDomainSuffix(domain);
        if (withoutTld.isBlank()) {
            return "";
        }

        // Handle prefixes like corp.vmedulife, in.experis, gds.ey
        if (withoutTld.contains(".")) {
            String[] dotParts = withoutTld.split("\\.");
            if (dotParts.length >= 2 && STRIPPABLE_SUBDOMAINS.contains(dotParts[0])) {
                withoutTld = dotParts[dotParts.length - 1];
            }
        }

        // Guard against purely numeric brand like "360.technology" -> "360"
        if (withoutTld.chars().allMatch(Character::isDigit)) {
            return Character.toUpperCase(domain.charAt(0)) + domain.substring(1);
        }

        return formatCompanyTokens(withoutTld);
    }

    private String stripDomainSuffix(String domain) {
        for (String multiTld : MULTI_PART_TLDS) {
            if (domain.endsWith(multiTld) && domain.length() > multiTld.length()) {
                return domain.substring(0, domain.length() - multiTld.length());
            }
        }
        int lastDot = domain.lastIndexOf('.');
        if (lastDot > 0) {
            return domain.substring(0, lastDot);
        }
        return domain;
    }

    private String formatCompanyTokens(String raw) {
        String[] parts = raw.split("[\\-.]");
        if (parts.length == 2 && parts[0].length() == 1 && !parts[1].isEmpty()) {
            // Preserve hyphenated 1-char prefixes like i-qode -> I-Qode
            return Character.toUpperCase(parts[0].charAt(0)) + "-" + capitalize(parts[1]);
        }
        List<String> formatted = new ArrayList<>();
        for (String p : parts) {
            if (!p.isBlank()) {
                formatted.add(capitalize(p));
            }
        }
        return formatted.isEmpty() ? capitalize(raw) : String.join(" ", formatted);
    }

    private String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private boolean isGenericToken(String token) {
        String lower = token.toLowerCase(Locale.ROOT).replaceAll("\\d+$", "");
        return GENERIC_PREFIXES.contains(lower) || lower.equals("team");
    }

    private String cleanNameToken(String raw) {
        String cleaned = raw.replaceAll("[^a-zA-Z]", "");
        if (cleaned.length() < 2) {
            return "Hiring Team";
        }
        String[] camelParts = cleaned.split("(?=[A-Z])");
        if (camelParts.length > 1 && camelParts[0].length() >= 3) {
            cleaned = camelParts[0];
        }
        return Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1).toLowerCase(Locale.ROOT);
    }
}
