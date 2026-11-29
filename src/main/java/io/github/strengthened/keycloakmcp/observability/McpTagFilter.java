package io.github.strengthened.keycloakmcp.observability;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.config.MeterFilter;
import io.quarkiverse.mcp.server.PromptManager;
import io.quarkiverse.mcp.server.ResourceManager;
import io.quarkiverse.mcp.server.ResourceTemplateManager;
import io.quarkiverse.mcp.server.ResourceTemplateManager.ResourceTemplateInfo;
import io.quarkiverse.mcp.server.ToolManager;

/**
 * Keeps the tag values of the quarkus-mcp-server request timers bounded: they come from the request, so a tool or
 * prompt name the server doesn't register becomes {@value #UNKNOWN}, and a resource URI becomes the URI of the
 * static resource or the template it matches.
 */
@Singleton
public class McpTagFilter implements MeterFilter {

    static final String UNKNOWN = "unknown";
    private static final String PREFIX = "mcp.server.requests.";
    private static final Pattern VARIABLE = Pattern.compile("\\{[^}]+}");

    @Inject
    ToolManager tools;
    @Inject
    PromptManager prompts;
    @Inject
    ResourceManager resources;
    @Inject
    ResourceTemplateManager templates;

    private final Map<String, Pattern> patterns = new ConcurrentHashMap<>();

    @Override
    public Meter.Id map(Meter.Id id) {
        if (!id.getName().startsWith(PREFIX)) {
            return id;
        }
        List<Tag> tags = id.getTags().stream().map(this::bounded).toList();
        return id.replaceTags(tags);
    }

    private Tag bounded(Tag tag) {
        String value = tag.getValue();
        return switch (tag.getKey()) {
            case "tool.name" -> Tag.of(tag.getKey(), value != null && tools.getTool(value) != null ? value : UNKNOWN);
            case "prompt.name" -> Tag.of(tag.getKey(),
                    value != null && prompts.getPrompt(value) != null ? value : UNKNOWN);
            case "resource.uri" -> Tag.of(tag.getKey(), resource(value));
            default -> tag;
        };
    }

    private String resource(String uri) {
        if (uri == null) {
            return UNKNOWN;
        }
        if (resources.getResource(uri) != null) {
            return uri;
        }
        for (ResourceTemplateInfo template : templates) {
            if (patterns.computeIfAbsent(template.uriTemplate(), McpTagFilter::pattern).matcher(uri).matches()) {
                return template.uriTemplate();
            }
        }
        return UNKNOWN;
    }

    /** A template variable matches one path segment, as in quarkus-mcp-server. */
    static Pattern pattern(String uriTemplate) {
        StringBuilder regex = new StringBuilder();
        Matcher variable = VARIABLE.matcher(uriTemplate);
        int end = 0;
        while (variable.find()) {
            regex.append(Pattern.quote(uriTemplate.substring(end, variable.start()))).append("[^/]+");
            end = variable.end();
        }
        return Pattern.compile(regex.append(Pattern.quote(uriTemplate.substring(end))).toString());
    }
}
