# Fluids and chemicals through crafting (0.0.1.8)

"Fluid" below means a fluid or a chemical of Mekanism: `FluidIdentifier` is either.

## What it does

**A crafting pipe can make a fluid.** With a Fluid Crafting Upgrade its screen gets a slot for a fluid
the machine makes, and with a Byproduct Upgrade one for a second fluid, each with an amount in mB for
one run of the recipe. They are the last two slots of `ModuleCrafter.liquidInventory`, whose amounts are in
`liquidAmounts` like those of the ingredients.

- The product is what is in the item output slot, in the fluid product slot, or in both. The one that is not
  ordered counts as a byproduct, as do the two byproduct slots.
- An order is taken out of the tanks beside the pipe, or beside a chassis on the side it points at, by the
  name of the fluid, and travels in a container like all fluids. The pipe connects to a tank only while
  its recipe makes a fluid.
- What is left over, and byproducts, wait in the machine as an extra: another order can have
  them, and otherwise they go to a pipe that takes them in. Without one they stay in the machine.
- Orders for fluids are saved with the pipe, next to those for items.

**The network can order a fluid that AE2 can craft.** A Fluid Provider Pipe on an ME Interface offers what the
network has patterns for, as the item provider does: it says beforehand how much AE2 can make and what it lacks,
hands the job over, sends the result, finds the job back after a restart, and gives up when it is cancelled. The
Fluid Request Pipe's screen lists what can be made, also by crafting pipes.

**AE2 can ask the network for a fluid.** A Fluid Request Pipe on an ME Interface offers AE2 every fluid the
network has or can make, as the Request Pipe does for items.

**Missing ingredients** of either kind are listed whichever kind was ordered.

**Chemicals in an AE2 network** need Applied Mekanistics. With it an ME Interface is a chemical tank
to the fluid pipes. `AEChemicals` is the only gate to that mod, and its class is not
loaded without it. Without the mod AE2 handles items and fluids; without Mekanism there are no chemicals.

## Radioactive chemicals

A crafting pipe can make them: they go from tank to tank in the pipes, as in 0.0.1.7. AE2 is left out of
their crafting in both directions, because a crafting CPU would hold them without any shielding. An AE2 network takes and
gives them only as far as its own storage does: Applied Mekanistics' cells refuse them, a storage bus on a
Radioactive Waste Barrel does not.

## Left out

- Refined Storage crafting of fluids. Its item crafting and its fluid storage are as before.
- Fuzzy matching for fluid products: a fluid is ordered by its exact name.
- Import of the fluids of a recipe from a machine: they are put into the slots by hand or from JEI.
- A machine with two tanks of the same fluid counts as one store.
- A fluid ingredient still needs a Fluid Satellite Pipe; the crafting pipe only takes fluids out.
- A Sneaky Upgrade does not change the side of a tank that the crafting pipe takes from.
- An AE2 pattern of the player's own that uses a radioactive chemical to make an item is left to AE2.
- Chemical storage of other mods, such as Mekanism's QIO, is not read.

## Tests

`FluidProductTests`, `AE2FluidTests`, `AE2ChemicalTests` and the product tests in `ChemicalTests`. Run
`gradlew runGameTestServer` three times: as it is, with `-PwithoutAppMek`, and with `-PwithoutMekanism`.
