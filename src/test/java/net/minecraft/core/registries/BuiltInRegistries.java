/*
 * Test fixture: a stand-in with the same bytecode shape as the game or library class of the same name, so the readers
 * in com.asdrucorp.intellip.language.bytecode are tested without the server jar (no network in tests, ever).
 */
package net.minecraft.core.registries;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.provider.ProviderTypes;

public final class BuiltInRegistries {

    public interface Bootstrap<T> {
        Object run(Registry<T> registry);
    }

    public static final Registry<Object> PROVIDER_TYPE = registerSimple(Registries.PROVIDER_TYPE, ProviderTypes::bootstrap);

    private static <T> Registry<T> registerSimple(ResourceKey<Object> key, Bootstrap<T> bootstrap) {
        return new Registry<>() { };
    }
}
