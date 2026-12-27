# Logistics Pipes: Draconic Arts Edition

This edition of the mod is developed and maintained using AI generated code and assets. The original mod is the work of its makers.

It is a fork of [Logistics Pipes: Rerouted](https://github.com/Edivad99/Logistics-Pipes-Rerouted) by NoZeroG and Edivad99. That mod goes back to the original Logistics Pipes, an idea by Krapht, in the 1.12.2 version by the RS485 team.

Pipes that bring you what you ask for: request items from a network, let it craft what is missing, and sort the rest. For
Minecraft 1.21.1 on NeoForge.

This is an **unofficial, changed version**. NoZeroG and Edivad99 did not make it and do not support it, so please report problems
with it in [our own issue tracker](https://github.com/Draconic-Arts-Automata/Logistics-Pipes/issues), not in theirs.

## What is different
Crafting through Applied Energistics 2 and Refined Storage, networks linked over any distance, all fluid pipes with
recipes, Mekanism chemicals in the pipes, and many fixes for lost items and server crashes. The full list, with the known limits,
is in [CHANGES.md](CHANGES.md).

It is still a work in progress: back up your world before you add it. It uses the same mod id as the original, so only one of the two
can be installed.

## Needed
- Minecraft 1.21.1
- NeoForge 21.1.50 or newer

Nothing else; Kotlin is inside the jar. Applied Energistics 2, Refined Storage, Mekanism, Applied Mekanistics, Entangled, Just
Enough Items and Jade are optional.

## Building
Java 21 is needed; Gradle finds or downloads it.

```bash
./gradlew build               # jar in build/libs/, with the unit tests
./gradlew runGameTestServer   # tests in a game world; also with -PwithoutMekanism and -PwithoutAppMek
./gradlew runClient           # a development client
```

[MIGRATION.md](MIGRATION.md) holds the original port's notes on Minecraft 1.20.1.

## Credits
- **Krapht**: the original mod
- **[The RS485 Logistics Pipes team](https://github.com/RS485/LogisticsPipes) and its contributors**: the code for Minecraft 1.12.2
- **NoZeroG**: the port to modern Minecraft
- **Edivad99**: the port to NeoForge 1.21.1 and later
- **Draconic Arts Automata**: the changes in this version

## Bugs and contact
Please report bugs in the [issue tracker](https://github.com/Draconic-Arts-Automata/Logistics-Pipes/issues).

## License
Minecraft Mod Public License 1.0.1, as the original: see [LICENSE.md](LICENSE.md). The build template is under the MIT License, see
[TEMPLATE_LICENSE.txt](TEMPLATE_LICENSE.txt).
