package io.github.strengthened.keycloakmcp.model;

/** One file of a tag's docs index: its path under {@code docs/}, its set and its size in bytes. */
public record DocTopic(String path, String set, long size) {
}
