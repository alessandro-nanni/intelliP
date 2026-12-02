/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core.component;

import com.mojang.serialization.Codec;
import net.minecraft.network.chat.ComponentSerialization;

import java.util.function.UnaryOperator;

public class DataComponents {

    public static final DataComponentType<Object> CUSTOM_NAME = register("custom_name",
            builder -> builder.persistent(ComponentSerialization.CODEC).cacheEncoding());
    public static final DataComponentType<Object> ITEM_NAME = register("item_name",
            builder -> builder.persistent(ComponentSerialization.CODEC).cacheEncoding());
    public static final DataComponentType<java.util.List<Object>> LORE = register("lore",
            builder -> builder.persistent(ComponentSerialization.CODEC.listOf()));
    public static final DataComponentType<Integer> DAMAGE = register("damage",
            builder -> builder.persistent(Codec.INT).networkSynchronized(null));
    public static final DataComponentType<Object> GLIDER = register("glider",
            builder -> builder.networkSynchronized(null));

    private static <T> DataComponentType<T> register(String name, UnaryOperator<DataComponentType.Builder<T>> builder) {
        return builder.apply(DataComponentType.builder()).build();
    }
}
