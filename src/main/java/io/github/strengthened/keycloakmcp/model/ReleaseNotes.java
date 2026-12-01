package io.github.strengthened.keycloakmcp.model;

import java.util.List;

/** {@code getReleaseNotes}: the release note files of a minor up to the version, newest first, from {@code docsTag}. */
public record ReleaseNotes(String version, String docsTag, boolean exactMatch, List<Note> notes) {

    public record Note(String path, String content) {
    }
}
