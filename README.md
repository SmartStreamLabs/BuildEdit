# BuildEdit

BuildEdit is a WorldEdit companion mod for previewing, transforming and placing
schematics, NBT structures and Litematica builds. This repository contains the
maintained source projects for every supported Minecraft and loader target.

## Version matrix

| Minecraft | Loader | Gradle project |
| --- | --- | --- |
| 1.19.2 | Forge | `forge1192` |
| 1.20.1 | Forge | `forge1201` |
| 1.21.1 | NeoForge | root project |
| 1.21.1 | Fabric | `fabric` |
| 1.21.5 | NeoForge | `neoforge1215` |
| 1.21.8 | NeoForge | `neoforge1218` |
| 1.21.10 | NeoForge | `neoforge12110` |
| 1.21.11 | NeoForge | `neoforge12111` |
| 26.1 | NeoForge | `neoforge261` |
| 26.1 | Fabric | `fabric261` |
| 26.1.2 | NeoForge | `neoforge2612` |
| 26.1.2 | Fabric | `fabric2612` |
| 26.2 | NeoForge | `neoforge262` |
| 26.2 | Fabric | `fabric262` |
| 26.3 | NeoForge | `neoforge263` |
| 26.3 | Fabric | `fabric263` |

The current mod version is defined centrally in `gradle.properties`.

## Requirements

- Java 17 for Forge 1.19.2 and 1.20.1.
- Java 21 for Minecraft 1.21.x.
- Java 25 for Minecraft 26.x.
- WorldEdit for the matching Minecraft version and loader.
- An internet connection for Gradle dependency resolution.

Minecraft 26.3 currently uses locally built WorldEdit 7.4.6 development
artifacts. Put those files in `test-mods/26.3/` before compiling or running the
26.3 projects. Third-party test mod JARs are deliberately excluded from Git.

## Building

Use the included Gradle wrapper from the repository root.

```powershell
# Examples
.\gradlew.bat :forge1201:build
.\gradlew.bat :fabric:build
.\gradlew.bat :neoforge263:build
.\gradlew.bat :fabric263:build
```

The NeoForge 1.21.1 project is the root project:

```powershell
.\gradlew.bat build
```

Build outputs are written to each project's `build/libs` directory and are not
tracked by Git.

## Development runs

```powershell
.\gradlew.bat :forge1201:runClient
.\gradlew.bat :fabric:runClient
.\gradlew.bat :neoforge263:runClient
.\gradlew.bat :fabric263:runClient
```

## Repository policy

- Source code, assets and Gradle configuration are tracked.
- Generated builds, caches, run directories, worlds, logs and crash reports are
  ignored.
- Third-party mod JARs and local test dependencies are not committed.
- Schematic files and user-created Minecraft worlds are not part of the source
  repository.

## License

BuildEdit is licensed under GPL-3.0-only. See `LICENSE`.
