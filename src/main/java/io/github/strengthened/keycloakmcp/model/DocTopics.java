package io.github.strengthened.keycloakmcp.model;

import java.util.List;

/** {@code listDocs}: the version asked or connected, the tag whose docs are listed, and the matching topics. */
public record DocTopics(String version, String docsTag, boolean exactMatch, List<DocTopic> topics) {
}
