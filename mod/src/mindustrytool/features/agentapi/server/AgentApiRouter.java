package mindustrytool.features.agentapi.server;

import arc.util.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AgentApiRouter {

    public static final class Match {
        private final AgentApiRoute route;
        private final Map<String, String> pathParams;

        Match(AgentApiRoute route, Map<String, String> pathParams) {
            this.route = route;
            this.pathParams = pathParams;
        }

        public AgentApiRoute route() {
            return route;
        }

        public Map<String, String> pathParams() {
            return pathParams;
        }
    }

    private final List<AgentApiRoute> routes = new ArrayList<>();
    private final List<CompiledRoute> compiled = new ArrayList<>();

    public void register(AgentApiRoute route) {
        for (AgentApiRoute existing : routes) {
            if (existing.method().equals(route.method()) && existing.path().equals(route.path())) {
                throw new IllegalStateException("Duplicate route: " + route.method() + " " + route.path());
            }
        }
        routes.add(route);
        compiled.add(new CompiledRoute(route));
        Collections.sort(compiled, Comparator.comparingInt((CompiledRoute c) -> c.staticSegments).reversed());
    }

    public List<AgentApiRoute> routes() {
        return Collections.unmodifiableList(routes);
    }

    public @Nullable Match resolve(String method, String path) {
        String[] segments = split(path);
        for (CompiledRoute candidate : compiled) {
            if (!candidate.route.method().equalsIgnoreCase(method)) {
                continue;
            }
            Map<String, String> params = candidate.match(segments);
            if (params != null) {
                return new Match(candidate.route, params);
            }
        }
        return null;
    }

    public Map<String, Object> catalog(String baseUrl, String workflow) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("version", "1");
        result.put("baseUrl", baseUrl);
        result.put("workflow", workflow);
        List<Map<String, Object>> list = new ArrayList<>();
        for (AgentApiRoute route : routes) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("method", route.method());
            entry.put("path", route.path());
            entry.put("summary", route.summary());
            List<Map<String, Object>> params = new ArrayList<>();
            for (AgentApiParam param : route.params()) {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("name", param.name());
                p.put("type", param.type());
                p.put("required", param.required());
                if (param.defaultValue() != null) {
                    p.put("default", param.defaultValue());
                }
                p.put("description", param.description());
                params.add(p);
            }
            entry.put("params", params);
            entry.put("returns", route.returns());
            entry.put("execution", route.execution().name().toLowerCase());
            entry.put("timeoutMs", route.timeoutMs());
            entry.put("batchable", route.batchable());
            list.add(entry);
        }
        result.put("routes", list);
        return result;
    }

    private static String[] split(String path) {
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return new String[0];
        }
        String trimmed = path.startsWith("/") ? path.substring(1) : path;
        if (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.isEmpty() ? new String[0] : trimmed.split("/");
    }

    private static final class CompiledRoute {
        final AgentApiRoute route;
        final String[] pattern;
        final int staticSegments;

        CompiledRoute(AgentApiRoute route) {
            this.route = route;
            this.pattern = split(route.path());
            int count = 0;
            for (String segment : pattern) {
                if (!segment.startsWith("{")) {
                    count++;
                }
            }
            this.staticSegments = count;
        }

        @Nullable
        Map<String, String> match(String[] segments) {
            if (segments.length != pattern.length) {
                return null;
            }
            Map<String, String> params = new LinkedHashMap<>();
            for (int i = 0; i < pattern.length; i++) {
                String part = pattern[i];
                if (part.startsWith("{") && part.endsWith("}")) {
                    if (segments[i].isEmpty()) {
                        return null;
                    }
                    params.put(part.substring(1, part.length() - 1), segments[i]);
                } else if (!part.equals(segments[i])) {
                    return null;
                }
            }
            return params;
        }
    }
}
