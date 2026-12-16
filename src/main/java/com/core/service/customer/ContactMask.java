package com.core.service.customer;

import java.util.regex.Pattern;

/**
 * Hides phone numbers, links and LINE ids in free text shown before a post is matched (note in the feed, an offer's
 * message) — new-menu-customers/design.md §8: contact details are shared only after the customer chooses.
 */
public final class ContactMask {

    static final String HIDDEN = "•••";

    // 9–10 digit Thai numbers, allowing spaces / dashes / dots between digits (02-123-4567, 081 234 5678, +66 81…)
    private static final Pattern PHONE = Pattern.compile("(?:\\+?66|0)(?:[\\s.-]?\\d){8,9}");
    private static final Pattern LINK = Pattern.compile("(?i)\\b(?:https?://|www\\.)\\S+|\\b\\S+\\.(?:com|net|org|co|me|ly|th)(?:/\\S*)?\\b");
    private static final Pattern LINE_ID = Pattern.compile("(?i)(?:line\\s*(?:id)?\\s*[:：]?\\s*@?|@)[a-z0-9._-]{3,}");

    private ContactMask() {
    }

    public static String mask(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        String masked = LINK.matcher(text).replaceAll(HIDDEN);
        masked = LINE_ID.matcher(masked).replaceAll(HIDDEN);
        return PHONE.matcher(masked).replaceAll(HIDDEN);
    }
}
