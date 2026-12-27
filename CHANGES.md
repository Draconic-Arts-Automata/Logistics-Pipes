# What this version changes

Logistics Pipes: Draconic Arts Edition is a changed version of
[Logistics Pipes: Rerouted](https://github.com/Edivad99/Logistics-Pipes-Rerouted) by NoZeroG and Edivad99, for Minecraft 1.21.1.
It starts from their commit `925a894cb793b00bb35071821c4b9d20b29371c6`. Everything below was added or fixed since then.

## New

### Crafting together with other storage mods
- **Applied Energistics 2 crafts for the pipes.** A Provider Logistics Pipe on an ME Interface also offers what the AE2 network
  has patterns for. An order is handed to AE2, and the result is sent on when it is done.
- **The pipes supply AE2.** A Request Logistics Pipe on an ME Interface offers AE2 everything the pipe network has or can craft. It
  shows as craftable in AE2's terminals. Neither side sends a request back to the one that asked.
- **Refined Storage crafts for the pipes**, through a Provider Logistics Pipe on an RS Interface.
- A store that several pipes can see is counted once.

### Linked networks
- Two pipe networks can be joined over any distance, and between dimensions, with bound blocks of the mod Entangled or with
  Mekanism's Quantum Entangloporters. The link ends as soon as one side is gone.

### Fluids and power
- The Basic Fluid Pipe and the Fluid Terminus.
- Recipes for all fluid pipes, the RF Power Provider and the Placement Rules Upgrade, and the programs that the Program Compiler
  lacked. The machine blocks drop themselves when mined.
- A crafting pipe can make a fluid, and a second one as a byproduct.
- Fluids can be ordered from AE2's crafting, and AE2 can order them from the pipes.
- An order for a fluid lists the missing ingredients. The fluid pipes have tooltips.

### Mekanism chemicals
- The fluid pipes carry every chemical of Mekanism as well. Chemicals can be requested, supplied, crafted with and crafted.
- With Applied Mekanistics, chemicals in an AE2 network can be used too.
- Radioactive chemicals are never put into an item. If a pipe that holds some is broken, they are released as radiation, as with
  Mekanism's own pipes. AE2 is left out of their crafting.

## Fixed

### Nothing gets lost
- Items and fluids on their way, things waiting to be sent, and orders stay when the world is saved and loaded. Crafting
  carries on after a restart, also in AE2 and Refined Storage.
- A crafting table is no longer emptied when another mod's recipe fails while loading.
- After a restart, things on their way wait for a pipe that has not loaded yet, and suppliers do not order anything twice.
- A fluid that nobody wants stays in its pipe instead of being destroyed. A broken pipe drops what is in it.

### Orders
- An order fails when its job in AE2 or Refined Storage was cancelled, instead of waiting forever.
- Two orders for the same item at Refined Storage both get made, and one that is short of ingredients is refused.
- A crafting pipe that needs a fluid but has no fluid satellite refuses the order and says why.
- Fluids of an AE2 or Refined Storage network are counted once and not promised twice.

### Pipes and blocks
- A pipe with several blocks next to it finds the right one.
- Pipes connect to AE2 and Refined Storage only through their Interfaces.
- Tanks that open only on the side facing the pipe are reached.
- The RF Power Provider takes the power that cables push into it, and keeps it when the world is loaded again.
- Things no longer stand still when a far end of the network starts later.

### Servers
- A server with upgraded pipes can stop; it used to wait forever while saving.
- Several crashes of dedicated servers are gone.
- One small network packet can no longer use up a server's memory (a fix by Edivad99, taken over from the original).

## Known limits
- Refined Storage cannot order from the pipes, and does not craft fluids for them.
- Fluids that one AE2 network sees of another through a storage bus are counted twice when the pipes read both networks.
- A fluid that a recipe needs still has to come through a Fluid Satellite Pipe.

More about [fluids and chemicals through crafting](docs/ae2-fluids.md) and [Mekanism chemicals](docs/chemicals.md) is in the source.
