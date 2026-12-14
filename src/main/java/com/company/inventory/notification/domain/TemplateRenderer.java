package com.company.inventory.notification.domain;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders simple {@code {{variable}}} templates and safely encodes untrusted values for HTML email.
 * Missing or still-unresolved placeholders fail permanently instead of producing malformed messages.
 */
public final class TemplateRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]+)\\s*}}");

    private TemplateRenderer() {
    }

    public static String render(NotificationTemplateEntity template, Map<String, Object> variables) {
        requireVariables(template, variables);
        String rendered = replace(template.getBody(), variables, template.getChannel());
        String subject = template.getSubject() == null
                ? null
                : replace(template.getSubject(), variables, template.getChannel());
        if (containsPlaceholder(rendered) || (subject != null && containsPlaceholder(subject))) {
            throw new TemplateRenderException(
                    "Template " + template.getTemplateCode() + " contains unresolved placeholders");
        }
        return rendered;
    }

    public static String renderSubject(NotificationTemplateEntity template, Map<String, Object> variables) {
        if (template.getSubject() == null) {
            return null;
        }
        requireVariables(template, variables);
        String subject = replace(template.getSubject(), variables, template.getChannel());
        if (containsPlaceholder(subject)) {
            throw new TemplateRenderException(
                    "Template " + template.getTemplateCode() + " contains unresolved placeholders");
        }
        return subject;
    }

    private static void requireVariables(NotificationTemplateEntity template, Map<String, Object> variables) {
        Set<String> required = splitVariables(template.getVariables());
        for (String name : required) {
            Object value = variables.get(name);
            if (value == null || String.valueOf(value).isBlank()) {
                throw new TemplateRenderException(
                        "Template " + template.getTemplateCode() + " requires variable " + name);
            }
        }
    }

    private static Set<String> splitVariables(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        Set<String> names = new HashSet<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                names.add(trimmed);
            }
        }
        return names;
    }

    private static String replace(String template, Map<String, Object> variables, NotificationChannel channel) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            Object rawValue = variables.get(name);
            if (rawValue == null) {
                throw new TemplateRenderException("No value supplied for template variable " + name);
            }
            String value = String.valueOf(rawValue);
            if (channel == NotificationChannel.EMAIL) {
                value = escapeHtml(value);
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static boolean containsPlaceholder(String value) {
        return PLACEHOLDER.matcher(value).find();
    }

    /**
     * Encodes the five HTML-significant characters so user-supplied values cannot inject markup.
     */
    public static String escapeHtml(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }
}
