package mindustrytool.features.agentapi.services;

import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;

public final class InstructionProvider {

    public static final String WORKFLOW =
            "Call GET /routes first, navigate UI with GET /ui/screen + /ui/* (zero-token, animated virtual cursor), "
                    + "inspect /state, /content, /networks/power, /blocks/status, and /events/recent, "
                    + "edit live maps with /editor/*, manage blueprints with /schematics*, explain visually with "
                    + "POST /overlay/draw, batch mutations with POST /batch, verify pixels with GET /screenshot.";

    private InstructionProvider() {
    }

    public static String render(String baseUrl, String token, AgentApiRouter router) {
        return render(baseUrl, token, false, false, router);
    }

    public static String render(String baseUrl, String token, boolean skipAuth, AgentApiRouter router) {
        return render(baseUrl, token, skipAuth, false, router);
    }

    public static String render(String baseUrl, String token, boolean skipAuth, boolean jsEnabled,
            AgentApiRouter router) {
        StringBuilder builder = new StringBuilder();
        builder.append("# Mindustry AI Agent API\n\n");
        builder.append("Base URL: `").append(baseUrl).append("`\n");
        if (skipAuth) {
            builder.append("Authentication: disabled (local loopback only)\n\n");
        } else {
            builder.append("Auth header: `Authorization: Bearer ").append(token).append("`\n\n");
        }
        builder.append("## Workflow\n");
        builder.append("1. Call `GET ").append(baseUrl).append("/routes` for the live route catalog and schemas.\n");
        builder.append("2. Inspect `GET /state`, `GET /content`, and `GET /blocks/around` before mutating.\n");
        builder.append("3. Use `POST /blocks/place`, `POST /links/create`, or `POST /batch` to build. Only if writing or debugging mlog, call `GET /logic/guide` first (`?instruction=<name>` for details, `?privileged=true` for world-processor ops) and use `POST /logic/write` with `strict: true`.\n");
        builder.append("4. Use `GET /ui/screen` (zero-token text/bounds, optional `includeWorld=true`) and `/ui/click`, `/ui/move`, `/ui/drag`, `/ui/scroll`, `/ui/type`, `/ui/key`, `/ui/back` to navigate UI with the virtual cursor.\n");
        builder.append("5. Use `/editor/*` to edit live maps (with animated brush strokes and undo), `/schematics*` for blueprints, `/networks/power` and `/blocks/status` for diagnostics, `/events/recent` for event deltas, and `POST /overlay/draw` to explain plans visually.\n");
        builder.append("6. Use `POST /pause`, `POST /step`, and `GET /screenshot` to verify behavior and visuals.\n");
        if (jsEnabled) {
            builder.append("7. Use `GET /source/search` and `GET /source/file` for Mindustry source reference, or `POST /js` for direct inspection.\n\n");
        } else {
            builder.append("7. Use `GET /source/search` and `GET /source/file` for Mindustry source reference (`POST /js` is disabled in settings).\n\n");
        }
        builder.append("## Quick example\n");
        builder.append("```sh\n");
        if (skipAuth) {
            builder.append("curl ").append(baseUrl).append("/state\n");
        } else {
            builder.append("curl -H \"Authorization: Bearer ").append(token).append("\" ").append(baseUrl)
                    .append("/state\n");
        }
        builder.append("```\n\n");
        builder.append("## Routes (").append(router.routes().size()).append(")\n");
        for (int i = 0; i < router.routes().size(); i++) {
            AgentApiRoute route = router.routes().get(i);
            builder.append("- `").append(route.method()).append(' ').append(route.path()).append("` - ")
                    .append(route.summary());
            if ("POST".equals(route.method()) && "/js".equals(route.path()) && !jsEnabled) {
                builder.append(" (currently disabled)");
            }
            builder.append('\n');
        }
        return builder.toString();
    }
}
