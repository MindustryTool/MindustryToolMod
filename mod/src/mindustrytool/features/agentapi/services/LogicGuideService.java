package mindustrytool.features.agentapi.services;

import arc.util.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import mindustry.Vars;
import mindustry.logic.ConditionOp;
import mindustry.logic.FetchType;
import mindustry.logic.LAccess;
import mindustry.logic.LExecutor;
import mindustry.logic.LLocate;
import mindustry.logic.LUnitControl;
import mindustry.logic.LogicOp;
import mindustry.logic.RadarSort;
import mindustry.logic.RadarTarget;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.logic.CanvasBlock;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicDisplay;
import mindustry.world.blocks.logic.LogicDisplay.GraphicsType;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.logic.MessageBlock;
import mindustry.world.blocks.logic.SwitchBlock;
import mindustry.world.blocks.logic.TileableLogicDisplay;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class LogicGuideService {

    private static final class InstructionDoc {
        final String name;
        final String category;
        final boolean privileged;
        final String syntax;
        final String summary;
        final String notes;
        final String example;

        InstructionDoc(String name, String category, boolean privileged, String syntax,
                String summary, String notes, String example) {
            this.name = name;
            this.category = category;
            this.privileged = privileged;
            this.syntax = syntax;
            this.summary = summary;
            this.notes = notes;
            this.example = example;
        }
    }

    private static final List<InstructionDoc> DOCS = buildDocs();
    private static final Map<String, InstructionDoc> BY_NAME = indexDocs(DOCS);

    private static final List<String> BASICS = Arrays.asList(
            "One instruction per line; variables auto-create on first write (default 0; unset links/objects are null).",
            "Numbers are IEEE-754 doubles; true/false are 1/0; strings use double quotes \"text\".",
            "Jump targets accept 0-based line indices or labels (loop:); POST /logic/write resolves labels.",
            "No arrays, maps, or functions: use memory-cell (64) or memory-bank (512) with read/write, and jump/@counter for subroutines.",
            "Built-in read-only vars: @counter, @time, @tick, @second, @minute, @waveNumber, @unit, @this, @thisx, @thisy, @links, @ipt, @mapw, @maph.",
            "Blocks must be linked first (POST /links/create) and referenced by link name (display1, cell1, message1) or getlink i.");

    private static final List<String> CONSTRAINTS = Arrays.asList(
            "Program length is capped at maxInstructions (use jump loops instead of unrolling).",
            "draw queues up to maxGraphicsBuffer ops before drawflush clears it; always flush before hitting the cap.",
            "print holds up to maxTextBuffer chars until printflush sends/clears the buffer.",
            "Display coords: (0,0) bottom-left in pixels. Color scales differ: draw color/clear take 0..255 ints (NOT 0..1, which renders black); packcolor/unpackcolor take 0..1 floats.",
            "equal null 0 is TRUE in mlog; use strictEqual when you need to distinguish null from 0.",
            "Division by 0 or invalid math yields null; out-of-bounds read/write silently fails or returns null.",
            "Privileged ops run only in world-processor; regular processors treat them as invalid or no-op.");

    private static final List<String> DEBUG_STEPS = Arrays.asList(
            "Write with POST /logic/write and \"strict\": true so invalid lines fail with HTTP 400 without overwriting.",
            "Inspect live state via GET /logic/read?x=<x>&y=<y> (code, links, ipt, counter, textBuffer, vars).",
            "Read or seed memory slots using GET /memory and POST /memory/write.",
            "Step deterministically: POST /pause, POST /step {\"ticks\": N}, then re-read /logic/read.",
            "Verify display output directly with GET /display/capture?x=<dx>&y=<dy> or GET /screenshot.",
            "Trace values quickly with print x (readable in textBuffer via /logic/read even without a message block).");

    private LogicGuideService() {
    }

    public static Map<String, Object> query(@Nullable String sectionRaw, @Nullable String instructionRaw,
            boolean includePrivileged) {
        if (instructionRaw != null && !instructionRaw.trim().isEmpty()) {
            return singleInstruction(instructionRaw.trim().toLowerCase(Locale.ROOT));
        }

        String section = sectionRaw != null && !sectionRaw.trim().isEmpty()
                ? sectionRaw.trim().toLowerCase(Locale.ROOT)
                : "overview";

        Map<String, Object> out = new LinkedHashMap<>();
        if ("overview".equals(section)) {
            out.put("limits", liveLimits());
            out.put("basics", BASICS);
            out.put("constraints", CONSTRAINTS);
            out.put("debug", DEBUG_STEPS);
            List<Map<String, Object>> blocks = liveLogicBlocks(false);
            if (!blocks.isEmpty()) {
                out.put("blocks", blocks);
            }
            out.put("instructions", compactSyntaxMap(false));
            if (includePrivileged) {
                out.put("worldInstructions", compactSyntaxMap(true));
            } else {
                out.put("worldOps", privilegedNames());
            }
            out.put("tip", "Pass ?instruction=<name> for full notes/enums/example; ?section=blocks for full build costs & power; ?section=world or ?privileged=true for world-processor ops.");
            return out;
        }
        if ("basics".equals(section)) {
            out.put("basics", BASICS);
            return out;
        }
        if ("blocks".equals(section)) {
            out.put("blocks", liveLogicBlocks(true));
            return out;
        }
        if ("constraints".equals(section)) {
            out.put("limits", liveLimits());
            out.put("constraints", CONSTRAINTS);
            return out;
        }
        if ("debug".equals(section)) {
            out.put("debug", DEBUG_STEPS);
            return out;
        }
        if ("instructions".equals(section)) {
            out.put("instructions", compactSyntaxMap(false));
            if (includePrivileged) {
                out.put("worldInstructions", compactSyntaxMap(true));
            } else {
                out.put("worldOps", privilegedNames());
            }
            return out;
        }
        if ("world".equals(section)) {
            out.put("worldInstructions", compactSyntaxMap(true));
            return out;
        }
        if ("all".equals(section)) {
            out.put("limits", liveLimits());
            out.put("basics", BASICS);
            out.put("blocks", liveLogicBlocks(true));
            out.put("constraints", CONSTRAINTS);
            out.put("debug", DEBUG_STEPS);
            out.put("instructions", compactSyntaxMap(false));
            out.put("worldInstructions", compactSyntaxMap(true));
            return out;
        }
        throw AgentApiException.badRequest(
                "Invalid section '" + section + "'. Valid: overview, basics, blocks, instructions, world, constraints, debug, all");
    }

    private static Map<String, Object> singleInstruction(String name) {
        InstructionDoc doc = BY_NAME.get(name);
        if (doc == null) {
            throw AgentApiException.notFound(
                    "Unknown instruction '" + name + "'. Valid: " + String.join(", ", BY_NAME.keySet()));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", doc.name);
        out.put("category", doc.category);
        out.put("privileged", doc.privileged);
        out.put("syntax", doc.syntax);
        out.put("summary", doc.summary);
        out.put("notes", doc.notes);
        out.put("example", doc.example);
        Map<String, Object> enums = liveEnumsFor(doc.name);
        if (!enums.isEmpty()) {
            out.put("enums", enums);
        }
        return out;
    }

    private static Map<String, Object> liveLimits() {
        Map<String, Object> limits = new LinkedHashMap<>();
        limits.put("maxInstructions", LExecutor.maxInstructions);
        limits.put("maxGraphicsBuffer", LExecutor.maxGraphicsBuffer);
        limits.put("maxDisplayBuffer", LExecutor.maxDisplayBuffer);
        limits.put("maxTextBuffer", LExecutor.maxTextBuffer);
        Map<String, Integer> ipt = readProcessorIpt();
        if (!ipt.isEmpty()) {
            limits.put("processorIpt", ipt);
        }
        return limits;
    }

    private static Map<String, Integer> readProcessorIpt() {
        Map<String, Integer> ipt = new LinkedHashMap<>();
        if (Vars.content == null || Vars.content.blocks() == null) {
            return ipt;
        }
        String[] names = { "micro-processor", "logic-processor", "hyper-processor", "world-processor" };
        for (String name : names) {
            Block block = Vars.content.block(name);
            if (block instanceof LogicBlock) {
                ipt.put(name, ((LogicBlock) block).instructionsPerTick);
            }
        }
        return ipt;
    }

    private static List<Map<String, Object>> liveLogicBlocks(boolean includeCosts) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (Vars.content == null || Vars.content.blocks() == null) {
            return list;
        }
        for (Block block : Vars.content.blocks()) {
            if (!isLogicBlock(block)) {
                continue;
            }
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("name", block.name);
            info.put("size", block.size + "x" + block.size);
            if (block.privileged) {
                info.put("privileged", true);
            }
            if (block instanceof LogicBlock) {
                LogicBlock logic = (LogicBlock) block;
                info.put("ipt", logic.instructionsPerTick);
                info.put("rangeTiles", Math.round(logic.range / 8f));
                if (includeCosts && logic.maxInstructionsPerTick > logic.instructionsPerTick) {
                    info.put("maxIpt", logic.maxInstructionsPerTick);
                }
            } else if (block instanceof TileableLogicDisplay) {
                TileableLogicDisplay tileable = (TileableLogicDisplay) block;
                info.put("displayPx", tileable.displaySize);
                info.put("maxMerge", tileable.maxDisplayDimensions);
            } else if (block instanceof LogicDisplay) {
                LogicDisplay display = (LogicDisplay) block;
                info.put("displayPx", display.displaySize);
            } else if (block instanceof MemoryBlock) {
                info.put("capacity", ((MemoryBlock) block).memoryCapacity);
            } else if (block instanceof MessageBlock) {
                info.put("maxChars", ((MessageBlock) block).maxTextLength);
            }
            if (includeCosts) {
                if (block.hasPower && block.consPower != null && block.consPower.usage > 0f) {
                    info.put("powerPerSec", Math.round(block.consPower.usage * 60f * 10f) / 10f);
                }
                if (block.requirements != null && block.requirements.length > 0) {
                    info.put("cost", formatCost(block.requirements));
                }
            }
            list.add(info);
        }
        return list;
    }

    private static boolean isLogicBlock(Block block) {
        return block instanceof LogicBlock
                || block instanceof LogicDisplay
                || block instanceof MemoryBlock
                || block instanceof MessageBlock
                || block instanceof SwitchBlock
                || block instanceof CanvasBlock;
    }

    private static String formatCost(ItemStack[] stacks) {
        StringBuilder sb = new StringBuilder();
        for (ItemStack stack : stacks) {
            if (stack == null || stack.item == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(stack.item.name).append(':').append(stack.amount);
        }
        return sb.toString();
    }

    private static Map<String, Object> liveEnumsFor(String name) {
        Map<String, Object> enums = new LinkedHashMap<>();
        if ("op".equals(name)) {
            enums.put("ops", enumNames(LogicOp.all));
        } else if ("jump".equals(name)) {
            enums.put("conditions", enumNames(ConditionOp.all));
        } else if ("sensor".equals(name) || "control".equals(name)) {
            enums.put("props", enumNames(LAccess.all));
        } else if ("radar".equals(name) || "uradar".equals(name)) {
            enums.put("targets", enumNames(RadarTarget.all));
            enums.put("sorts", enumNames(RadarSort.all));
        } else if ("ucontrol".equals(name)) {
            enums.put("commands", enumNames(LUnitControl.all));
        } else if ("ulocate".equals(name)) {
            enums.put("find", enumNames(LLocate.all));
        } else if ("fetch".equals(name)) {
            enums.put("types", enumNames(FetchType.all));
        } else if ("draw".equals(name)) {
            enums.put("types", enumNames(GraphicsType.all));
        } else if ("lookup".equals(name)) {
            enums.put("types", Arrays.asList("item", "block", "liquid", "unit", "team"));
        }
        return enums;
    }

    private static List<String> enumNames(Enum<?>[] values) {
        List<String> names = new ArrayList<>(values.length);
        for (Enum<?> value : values) {
            names.add(value.name());
        }
        return names;
    }

    private static Map<String, Map<String, String>> compactSyntaxMap(boolean privileged) {
        Map<String, Map<String, String>> grouped = new LinkedHashMap<>();
        for (InstructionDoc doc : DOCS) {
            if (doc.privileged != privileged) {
                continue;
            }
            Map<String, String> bucket = grouped.computeIfAbsent(doc.category, key -> new LinkedHashMap<>());
            bucket.put(doc.name, doc.syntax);
        }
        return grouped;
    }

    private static List<String> privilegedNames() {
        List<String> names = new ArrayList<>();
        for (InstructionDoc doc : DOCS) {
            if (doc.privileged) {
                names.add(doc.name);
            }
        }
        return names;
    }

    private static Map<String, InstructionDoc> indexDocs(List<InstructionDoc> docs) {
        Map<String, InstructionDoc> map = new LinkedHashMap<>();
        for (InstructionDoc doc : docs) {
            map.put(doc.name, doc);
        }
        return Collections.unmodifiableMap(map);
    }

    private static List<InstructionDoc> buildDocs() {
        return Collections.unmodifiableList(Arrays.asList(
                new InstructionDoc("read", "io", false,
                        "read result cell index",
                        "Read slot index from memory-cell/bank/world-cell or string char.",
                        "0-based index. Out-of-bounds yields null without throwing.",
                        "read hp cell1 0"),
                new InstructionDoc("write", "io", false,
                        "write value cell index",
                        "Write numeric value to memory-cell/bank/world-cell slot.",
                        "Cannot store objects/strings in memory cells; indices 0..capacity-1.",
                        "write 42 cell1 0"),
                new InstructionDoc("draw", "io", false,
                        "draw <type> x y p1 p2 p3 p4",
                        "Queue a graphics command in the display buffer.",
                        "Max 256 queued ops before drawflush. (0,0) is bottom-left. draw color and draw clear take r g b [a] in 0..255 ints (NOT 0..1; 1 renders nearly black). draw col takes %rrggbbaa or packcolor output. Pass ?instruction=draw for all GraphicsTypes.",
                        "draw clear 0 0 0 0 0 0\ndraw color 255 80 80 255 0 0\ndraw rect 10 10 20 20 0 0"),
                new InstructionDoc("drawflush", "io", false,
                        "drawflush display",
                        "Flush queued draw ops to a logic-display / large / tile display.",
                        "Clears graphicsBuffer after flush. Required for draws to appear.",
                        "drawflush display1"),
                new InstructionDoc("print", "io", false,
                        "print value",
                        "Append value to textBuffer (max 400 chars).",
                        "Overflow is dropped until printflush. Readable via GET /logic/read textBuffer.",
                        "print \"hp=\"\nprint hp"),
                new InstructionDoc("printchar", "io", false,
                        "printchar code",
                        "Append a Unicode character by numeric code point to textBuffer.",
                        "Useful for newlines (10) or symbols.",
                        "printchar 10"),
                new InstructionDoc("format", "io", false,
                        "format value",
                        "Replace next {0}..{9} placeholder in textBuffer with value.",
                        "Matches Mindustry bundle-style placeholders placed via print first.",
                        "print \"x={0}\"\nformat x"),
                new InstructionDoc("printflush", "io", false,
                        "printflush message",
                        "Send textBuffer to a linked message block and clear textBuffer.",
                        "Always clears buffer even if target is null.",
                        "printflush message1"),
                new InstructionDoc("getlink", "block", false,
                        "getlink result index",
                        "Get the linked building at 0-based index (0..@links-1).",
                        "Pair with @links in a loop to iterate arbitrary linked blocks.",
                        "getlink b 0"),
                new InstructionDoc("control", "block", false,
                        "control <prop> block p1 p2 p3 p4",
                        "Set a controllable property on a linked block.",
                        "Common props: enabled (0/1), shoot (x y shoot), shootp (unit shoot), config (val), color (packed). Check ?instruction=control.",
                        "control enabled switch1 0 0 0 0"),
                new InstructionDoc("radar", "block", false,
                        "radar <t1> <t2> <t3> <sort> turret order result",
                        "Find an enemy/ally unit in range of a linked turret/block.",
                        "order=1 nearest/first, 0 farthest/last. Returns null if none found.",
                        "radar enemy any any distance duo1 1 target"),
                new InstructionDoc("sensor", "block", false,
                        "sensor result target @prop",
                        "Read a property from a building, unit, or item/liquid type.",
                        "Prefix property with @ (e.g. @health, @x, @y, @enabled, @dead, @copper). Pass ?instruction=sensor for all live LAccess props.",
                        "sensor hp @unit @health"),
                new InstructionDoc("set", "op", false,
                        "set target value",
                        "Assign a literal, variable, or link to target.",
                        "Also copies references for units/buildings.",
                        "set i 0"),
                new InstructionDoc("op", "op", false,
                        "op <op> result a b",
                        "Perform math, bitwise, comparison, or trig operation.",
                        "Unary ops ignore b. Trig uses degrees. Invalid math/div0 yields null. Pass ?instruction=op for all 45 live ops.",
                        "op add i i 1\nop sin y angle 0"),
                new InstructionDoc("lookup", "op", false,
                        "lookup <type> result id",
                        "Look up content object (item, block, liquid, unit, team) by numeric ID.",
                        "Useful with @itemCount, @blockCount, @liquidCount, @unitCount.",
                        "lookup item it 0"),
                new InstructionDoc("packcolor", "op", false,
                        "packcolor result r g b a",
                        "Pack normalized 0..1 RGBA floats into a single color number.",
                        "Pack normalized 0..1 RGBA floats (NOT 0..255) into a single color number for draw col or control color.",
                        "packcolor c 1 0.5 0 1"),
                new InstructionDoc("unpackcolor", "op", false,
                        "unpackcolor r g b a color",
                        "Unpack a packed color number into 0..1 RGBA variables.",
                        "Unpack a packed color number into 0..1 RGBA floats (NOT 0..255). Inverse of packcolor.",
                        "unpackcolor r g b a c"),
                new InstructionDoc("select", "op", false,
                        "select result <cond> a b valIfTrue valIfFalse",
                        "Branchless conditional assignment (ternary).",
                        "Saves jump instructions in hot loops.",
                        "select mode greaterThan hp 50 1 0"),
                new InstructionDoc("wait", "flow", false,
                        "wait seconds",
                        "Pause processor execution for seconds (float).",
                        "Yields execution cleanly without burning CPU ticks.",
                        "wait 0.5"),
                new InstructionDoc("stop", "flow", false,
                        "stop",
                        "Halt execution at the current line until reset.",
                        "Rarely needed; use end to restart from line 0.",
                        "stop"),
                new InstructionDoc("end", "flow", false,
                        "end",
                        "Jump back to line 0 on the next tick.",
                        "Implicit at the end of every program.",
                        "end"),
                new InstructionDoc("jump", "flow", false,
                        "jump target <cond> a b",
                        "Conditionally jump to line index or label.",
                        "Use strictEqual to tell null from 0. Always prefer labels (loop:) over raw line numbers.",
                        "jump done lessThanEq hp 0"),
                new InstructionDoc("ubind", "unit", false,
                        "ubind @unitType",
                        "Bind the next alive unit of your team matching type into @unit.",
                        "Cycles through units; sets @unit to null if none exist. Check @unit before ucontrol.",
                        "ubind @poly"),
                new InstructionDoc("ucontrol", "unit", false,
                        "ucontrol <cmd> p1 p2 p3 p4 p5",
                        "Command the currently bound @unit.",
                        "Must bind with ubind first. Pass ?instruction=ucontrol for all commands.",
                        "ucontrol approach x y 5 0 0"),
                new InstructionDoc("uradar", "unit", false,
                        "uradar <t1> <t2> <t3> <sort> 0 order result",
                        "Radar scan around the currently bound @unit.",
                        "Requires ubind first; middle literal is ignored (0).",
                        "uradar enemy any any distance 0 1 target"),
                new InstructionDoc("ulocate", "unit", false,
                        "ulocate <find> <group> <enemy> <ore> outX outY found building",
                        "Locate ore, building, spawn, or damaged building via @unit.",
                        "Sets found to 1/0; enemy is true/false; building is null for ore/spawn.",
                        "ulocate ore core false @copper ox oy found b"),
                new InstructionDoc("getblock", "world", true,
                        "getblock <layer> result x y",
                        "Read floor/ore/block/building at tile (x,y).",
                        "World-processor only. layers: floor, ore, block, building.",
                        "getblock building b 10 10"),
                new InstructionDoc("setblock", "world", true,
                        "setblock <layer> block x y team rotation",
                        "Set floor/ore/block at tile (x,y).",
                        "World-processor only.",
                        "setblock block @router 10 10 @sharded 0"),
                new InstructionDoc("spawn", "world", true,
                        "spawn @unitType x y rotation team result",
                        "Spawn a unit at world coords.",
                        "World-processor only.",
                        "spawn @dagger 100 100 0 @crux u"),
                new InstructionDoc("status", "world", true,
                        "status <clear> @status unit duration",
                        "Apply or clear a status effect on a unit.",
                        "World-processor only. clear is true/false.",
                        "status false @burning u 5"),
                new InstructionDoc("weathersense", "world", true,
                        "weathersense result @weather",
                        "Check whether a weather effect is active (1/0).",
                        "World-processor only.",
                        "weathersense active @rain"),
                new InstructionDoc("weatherset", "world", true,
                        "weatherset @weather state",
                        "Enable or disable a weather effect.",
                        "World-processor only.",
                        "weatherset @rain true"),
                new InstructionDoc("spawnwave", "world", true,
                        "spawnwave x y natural",
                        "Trigger a wave spawn.",
                        "World-processor only.",
                        "spawnwave 0 0 true"),
                new InstructionDoc("setrule", "world", true,
                        "setrule <rule> value p1 p2 p3 p4",
                        "Modify a map rule at runtime.",
                        "World-processor only.",
                        "setrule waveTimer 1 0 0 0 0"),
                new InstructionDoc("message", "world", true,
                        "message <type> duration out",
                        "Show textBuffer as notify, mission, announce, or toast.",
                        "World-processor only.",
                        "message notify 3 @wait"),
                new InstructionDoc("cutscene", "world", true,
                        "cutscene <action> p1 p2 p3 p4",
                        "Pan/zoom camera or stop cutscene.",
                        "World-processor only. actions: pan, zoom, stop.",
                        "cutscene pan 100 100 2 0"),
                new InstructionDoc("effect", "world", true,
                        "effect <name> x y rotation color data",
                        "Spawn a visual effect.",
                        "World-processor only.",
                        "effect explode 100 100 0 %ff0000 0"),
                new InstructionDoc("explosion", "world", true,
                        "explosion team x y radius damage air ground pierce effect",
                        "Trigger an explosion.",
                        "World-processor only.",
                        "explosion @crux 100 100 20 50 true true false true"),
                new InstructionDoc("setrate", "world", true,
                        "setrate ipt",
                        "Change this world-processor's instructions per tick.",
                        "World-processor only.",
                        "setrate 20"),
                new InstructionDoc("fetch", "world", true,
                        "fetch <type> result team index filter",
                        "Fetch unit, player, core, or building by team and index.",
                        "World-processor only. Pass ?instruction=fetch for all FetchTypes.",
                        "fetch core c @sharded 0 @air"),
                new InstructionDoc("sync", "world", true,
                        "sync var",
                        "Broadcast a variable value to multiplayer clients.",
                        "World-processor only.",
                        "sync score"),
                new InstructionDoc("getflag", "world", true,
                        "getflag result name",
                        "Read a global boolean logic flag.",
                        "World-processor only.",
                        "getflag done \"boss\""),
                new InstructionDoc("setflag", "world", true,
                        "setflag name value",
                        "Set a global boolean logic flag.",
                        "World-processor only.",
                        "setflag \"boss\" true"),
                new InstructionDoc("setprop", "world", true,
                        "setprop @prop target value",
                        "Mutate a unit or building property directly.",
                        "World-processor only.",
                        "setprop @health u 100"),
                new InstructionDoc("playsound", "world", true,
                        "playsound positional @sound volume pitch pan x y limit",
                        "Play a sound effect.",
                        "World-processor only.",
                        "playsound false @sfx-bang 1 1 0 0 0 true"),
                new InstructionDoc("playmusic", "world", true,
                        "playmusic sound volume pitch pan",
                        "Play music track.",
                        "World-processor only.",
                        "playmusic @boss1 1 1 0"),
                new InstructionDoc("makemarker", "world", true,
                        "makemarker <type> id x y replace",
                        "Create a world map marker.",
                        "World-processor only.",
                        "makemarker shape 1 100 100 true"),
                new InstructionDoc("setmarker", "world", true,
                        "setmarker <prop> id p1 p2 p3",
                        "Configure an existing world map marker.",
                        "World-processor only.",
                        "setmarker pos 1 120 120 0"),
                new InstructionDoc("localeprint", "world", true,
                        "localeprint key",
                        "Append localized bundle text to textBuffer.",
                        "World-processor only.",
                        "localeprint \"wave.title\""),
                new InstructionDoc("query", "world", true,
                        "query <type> result x y width height team filter",
                        "Query entities in a rectangular region.",
                        "World-processor only.",
                        "query unit u 0 0 100 100 @crux @air"),
                new InstructionDoc("spawnbullet", "world", true,
                        "spawnbullet type team x y angle damage speed lifetime",
                        "Spawn a bullet projectile.",
                        "World-processor only.",
                        "spawnbullet @standardCopper @crux 100 100 0 10 4 60"),
                new InstructionDoc("clientdata", "world", true,
                        "clientdata channel content reliable",
                        "Send custom client packet data.",
                        "World-processor only.",
                        "clientdata \"chan\" \"hi\" true")));
    }
}
