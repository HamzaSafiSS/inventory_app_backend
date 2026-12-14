package com.company.inventory.notification.domain;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Deterministic template precedence resolver supporting company overrides, language preference
 * (with English fallback), and template versioning.
 */
public final class NotificationTemplateSelector {

    private static final String DEFAULT_LANGUAGE = "en";

    private NotificationTemplateSelector() {
    }

    public static List<NotificationTemplateEntity> selectByChannel(
            Collection<NotificationTemplateEntity> candidates,
            String preferredLanguage
    ) {
        String normalizedLanguage = normalizeLanguage(preferredLanguage);
        Map<NotificationChannel, NotificationTemplateEntity> selected = new LinkedHashMap<>();
        for (NotificationTemplateEntity candidate : candidates) {
            NotificationTemplateEntity current = selected.get(candidate.getChannel());
            if (current == null || isPreferred(candidate, current, normalizedLanguage)) {
                selected.put(candidate.getChannel(), candidate);
            }
        }
        return List.copyOf(selected.values());
    }

    public static List<NotificationTemplateEntity> selectEffectiveForCompany(
            Collection<NotificationTemplateEntity> candidates,
            UUID companyId,
            String preferredLanguage
    ) {
        String normalizedLanguage = normalizeLanguage(preferredLanguage);
        Map<String, NotificationTemplateEntity> selected = new LinkedHashMap<>();
        for (NotificationTemplateEntity candidate : candidates) {
            if (!candidate.isActive()) {
                continue;
            }
            if (candidate.getCompanyId() != null && !candidate.getCompanyId().equals(companyId)) {
                continue;
            }
            String key = candidate.getNotificationType() + "|" + candidate.getChannel().name();
            NotificationTemplateEntity current = selected.get(key);
            if (current == null || isPreferred(candidate, current, normalizedLanguage)) {
                selected.put(key, candidate);
            }
        }
        return List.copyOf(selected.values());
    }

    private static boolean isPreferred(
            NotificationTemplateEntity candidate,
            NotificationTemplateEntity current,
            String preferredLanguage
    ) {
        int candidateLangScore = languageScore(candidate.getLanguage(), preferredLanguage);
        int currentLangScore = languageScore(current.getLanguage(), preferredLanguage);
        if (candidateLangScore != currentLangScore) {
            return candidateLangScore > currentLangScore;
        }
        boolean candidateCompany = candidate.getCompanyId() != null;
        boolean currentCompany = current.getCompanyId() != null;
        if (candidateCompany != currentCompany) {
            return candidateCompany;
        }
        return candidate.getTemplateVersion() > current.getTemplateVersion();
    }

    private static int languageScore(String templateLanguage, String preferredLanguage) {
        String normalized = normalizeLanguage(templateLanguage);
        if (normalized.equals(preferredLanguage)) {
            return 2;
        }
        if (DEFAULT_LANGUAGE.equals(normalized)) {
            return 1;
        }
        return 0;
    }

    private static String normalizeLanguage(String language) {
        if (language == null || language.isBlank()) {
            return DEFAULT_LANGUAGE;
        }
        return language.trim().toLowerCase(Locale.ROOT);
    }
}

