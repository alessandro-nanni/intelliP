/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.util;

import com.mojang.serialization.Codec;

public final class ExtraCodecs {

    public static final class LateBoundIdMapper<I, V> {

        public LateBoundIdMapper<I, V> put(I id, V value) {
            return this;
        }

        public Codec<I> codec(Codec<I> idCodec) {
            return idCodec;
        }
    }
}
