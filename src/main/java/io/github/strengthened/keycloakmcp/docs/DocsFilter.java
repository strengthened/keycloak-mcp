package io.github.strengthened.keycloakmcp.docs;

import java.util.Set;

import jakarta.inject.Singleton;

import io.quarkiverse.mcp.server.FilterContext;
import io.quarkiverse.mcp.server.PromptFilter;
import io.quarkiverse.mcp.server.PromptManager.PromptInfo;
import io.quarkiverse.mcp.server.ResourceTemplateFilter;
import io.quarkiverse.mcp.server.ResourceTemplateManager.ResourceTemplateInfo;
import io.quarkiverse.mcp.server.ToolFilter;
import io.quarkiverse.mcp.server.ToolManager.ToolInfo;

/**
 * Hides the doc tools, the docs template and the {@code review-upgrade} prompt from the lists, and refuses them when
 * called, under {@code MCP_DOCS_ENABLED=false}. quarkus-mcp-server treats a filter that throws as passed, so this one
 * only compares names.
 */
@Singleton
class DocsFilter implements ToolFilter, ResourceTemplateFilter, PromptFilter {

    static final Set<String> TOOLS = Set.of("listDocs", "getDoc", "getReleaseNotes");
    static final String TEMPLATE = "doc";
    static final String PROMPT = "review-upgrade";

    private final boolean enabled;

    DocsFilter(DocsConfig config) {
        this.enabled = config.enabled();
    }

    @Override
    public boolean test(ToolInfo tool, FilterContext context) {
        return enabled || !TOOLS.contains(tool.name());
    }

    @Override
    public boolean test(ResourceTemplateInfo template, FilterContext context) {
        return enabled || !TEMPLATE.equals(template.name());
    }

    @Override
    public boolean test(PromptInfo prompt, FilterContext context) {
        return enabled || !PROMPT.equals(prompt.name());
    }
}
