plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

// Mod version comes from gradle.properties (modVersion). It must match the
// VERSION constant in src/main/java/structura/Structura.java.
//
// Standard tasks provided by the GTNH convention plugin:
//   ./gradlew build      -> build/libs/structura-<version>.jar
//   ./gradlew runClient  -> dev client with Angelica + NEI

// Bundle the live anchor protocol and local client with the mod. No Python runtime is needed by Forge.
tasks.named<ProcessResources>("processResources") {
    from("tools/anchor") {
        include("agent.py", "README.md", "beam.json", "pavilion.json")
        into("assets/structura/agent")
    }
}

sourceSets {
    main {
        java {
            // structura/mixin holds an early injection implementation that is never
            // loaded at runtime: neither the manifest nor the core plugin declares a
            // MixinConfig. The classes need the org.spongepowered.asm API to compile,
            // and UniMixins is not on the GTNH Maven, so they are excluded instead of
            // pulling in a private-repo dependency for a handful of dead classes.
            exclude("structura/mixin/**")
        }
    }
}
