package com.asdrucorp.intellip.language.bytecode;

import com.asdrucorp.intellip.language.argument.GameArgumentInfo;

import java.lang.classfile.MethodModel;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads, from the game's code, what each argument parser of {@code commands.json} accepts. The game registers its
 * parsers in {@code ArgumentTypeInfos} ({@code register(registry, "slot_source", SlotSourceArgument.class, …)}); each
 * argument class then says which registry it reads (a registry key passed to a constructor:
 * {@code new ResourceOrIdArgument(context, Registries.SLOT_SOURCE, …)}) and what it suggests (the stream handed to
 * {@code SharedSuggestionProvider.suggest} in {@code listSuggestions}, or the enum given to a
 * {@code StringRepresentableArgument}).
 *
 * <p>Needs a jar with readable class names (Minecraft 26.1 and later ship unobfuscated); older jars give nothing and the
 * IDE keeps its built-in defaults.
 */
public final class GameArguments {

    static final String ARGUMENT_TYPE_INFOS = "net/minecraft/commands/synchronization/ArgumentTypeInfos";
    private static final String SUGGESTION_PROVIDER = "net/minecraft/commands/SharedSuggestionProvider";

    private GameArguments() {
    }

    /** Every parser the game registers, by parser id ({@code minecraft:entity}, {@code brigadier:bool}). */
    public static Map<String, GameArgumentInfo> read(ClassIndex classes) {
        GameCode code = new GameCode(classes);
        Map<String, String> argumentClasses = new LinkedHashMap<>();
        for (MethodModel method : classes.methods(ARGUMENT_TYPE_INFOS)) {
            for (Value call : classes.facts(ARGUMENT_TYPE_INFOS, method).calls()) {
                if (call instanceof Value.Call c) {
                    registration(c.args(), argumentClasses);
                }
            }
        }
        Map<String, GameArgumentInfo> infos = new LinkedHashMap<>();
        argumentClasses.forEach((parser, argumentClass) -> {
            try {
                infos.put(parser, describe(code, parser, argumentClass));
            } catch (RuntimeException e) {
                infos.put(parser, new GameArgumentInfo(parser, null, List.of()));
            }
        });
        return infos;
    }

    /** {@code register(registry, "name", Name.class, info)}: a string followed by a class literal. */
    private static void registration(List<Value> args, Map<String, String> found) {
        for (int i = 0; i + 1 < args.size(); i++) {
            String name = Value.string(args.get(i));
            if (name != null && args.get(i + 1) instanceof Value.Const(Value.ClassRef(String argumentClass))) {
                found.putIfAbsent(name.indexOf(':') >= 0 ? name : "minecraft:" + name, argumentClass);
                return;
            }
        }
    }

    private static GameArgumentInfo describe(GameCode code, String parser, String argumentClass) {
        String registry = null;
        Set<String> values = new LinkedHashSet<>();
        for (Interpreter.Facts constructor : code.factsNamed(argumentClass, "<init>")) {
            for (Value call : constructor.calls()) {
                List<Value> args = switch (call) {
                    case Value.Call c -> c.args();
                    case Value.New n -> n.args();
                    default -> List.of();
                };
                for (Value arg : args) {
                    if (registry == null) {
                        registry = code.registryOf(arg);
                    }
                    // StringRepresentableArgument(Codec, Supplier<E[]>): the values come from the supplier
                    if (call instanceof Value.Call c && c.name().equals("<init>") && arg instanceof Value.Lambda) {
                        values.addAll(code.strings(arg));
                    }
                }
            }
        }
        String owner = argumentClass;
        for (int depth = 0; owner != null && depth < 4; depth++) {
            for (Interpreter.Facts suggestions : code.factsNamed(owner, "listSuggestions")) {
                for (Value call : suggestions.calls()) {
                    if (call instanceof Value.Call c && c.owner().equals(SUGGESTION_PROVIDER)
                            && c.name().startsWith("suggest") && !c.args().isEmpty()) {
                        values.addAll(code.strings(c.args().getFirst()));
                    }
                }
            }
            if (!values.isEmpty()) {
                break;
            }
            owner = code.classes().superclass(owner).filter(name -> name.startsWith("net/minecraft/")).orElse(null);
        }
        return new GameArgumentInfo(parser, registry, List.copyOf(values));
    }
}
