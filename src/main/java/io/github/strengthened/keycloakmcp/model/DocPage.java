package io.github.strengthened.keycloakmcp.model;

import java.util.List;

/**
 * {@code getDoc}: one page of a topic's raw AsciiDoc, from the tag {@code docsTag}. {@code nextOffset} is the offset
 * of the next page, null at the end.
 */
public record DocPage(String version, String docsTag, boolean exactMatch, String path, String title, String sourceUrl,
        List<String> includes, String content, Integer nextOffset) {
}
