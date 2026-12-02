plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

// Mod version comes from gradle.properties (modVersion). It must match the
// VERSION constant in src/main/java/structura/Structura.java.
//
// Standard tasks provided by the GTNH convention plugin:
//   ./gradlew build      -> build/libs/structura-<version>.jar
//   ./gradlew runClient  -> dev client with Angelica + NEI
