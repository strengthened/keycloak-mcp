package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * Sends the docs client through one HTTP proxy, except for hosts named in the no-proxy list: an exact name, or an
 * entry starting with {@code .} that matches the end of the host. The JDK client ignores {@code HTTPS_PROXY}, so the
 * docs client gets this selector instead.
 */
final class DocsProxySelector extends ProxySelector {

    private final Proxy proxy;
    private final List<String> noProxy;

    DocsProxySelector(String proxy, List<String> noProxy) {
        URI uri = URI.create("http://" + proxy.strip());
        if (uri.getHost() == null || uri.getPort() < 0 || !(uri.getPath() == null || uri.getPath().isEmpty())) {
            throw new IllegalArgumentException("MCP_DOCS_PROXY must be host:port, got " + proxy);
        }
        this.proxy = new Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(uri.getHost(), uri.getPort()));
        this.noProxy = noProxy.stream().map(String::strip).filter(e -> !e.isEmpty())
                .map(e -> e.toLowerCase(Locale.ROOT)).toList();
    }

    @Override
    public List<Proxy> select(URI uri) {
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        boolean direct = noProxy.stream().anyMatch(e -> e.startsWith(".") ? host.endsWith(e) : host.equals(e));
        return List.of(direct ? Proxy.NO_PROXY : proxy);
    }

    @Override
    public void connectFailed(URI uri, SocketAddress address, IOException error) {
        // the docs client reports the failure itself
    }
}
