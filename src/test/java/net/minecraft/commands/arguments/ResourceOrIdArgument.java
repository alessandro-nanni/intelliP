/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import net.minecraft.resources.ResourceKey;

public class ResourceOrIdArgument implements ArgumentType<String> {

    public ResourceOrIdArgument(ResourceKey<Object> registry) {
    }

    @Override
    public String parse(StringReader reader) {
        return reader.readUnquotedString();
    }
}
