# Mekanism chemicals

Logistics Pipes moves every Mekanism chemical (gases, infusion types, pigments and slurries, which are
one type in Mekanism 10.7) the way it moves fluids. Mekanism stays optional.

## One set of pipes

There are no separate chemical pipes. The fluid pipes carry chemicals too: the provider, insertion,
extractor, basic, terminus, supplier Mk2, satellite and request pipes, and the fluid slots of a crafting
pipe. Many Mekanism machines have both a fluid and a chemical side (an Electrolytic Separator takes water
and gives hydrogen), and a second set would have repeated eight pipes, their screens, packets, recipes
and programs.

What changes for a network that is there already: a fluid pipe beside a Mekanism machine now sees the
machine's chemicals as well. A Fluid Provider offers them, and a Fluid Extractor takes them.

The Request Table asks for items only, as before. Fluids and chemicals are requested with the Fluid
Request Pipe. An item ordered at the table can need chemicals to craft.

## Identity

`FluidIdentifier` is either a fluid with its components, or a chemical, held by its registry id. The core
never touches a Mekanism class: what it has to ask goes through `IChemicalSupport`, implemented in
`logisticspipes.integrations.mekanism` with Mekanism's public API and registered only when Mekanism is
loaded. Without Mekanism, a chemical left in a saved world keeps its id and amount and is not discarded.

`makeFluidStack` refuses a chemical with an exception. An empty stack in its place would lose the content
without a trace.

## Blocks beside a pipe

A block is asked for its chemical capability (`mekanism:chemical_handler`) on the side that faces the
pipe, so the side settings of Mekanism's machines decide what a pipe can take and give. A block with
fluids and chemicals is offered to the pipes as one tank with two parts.

Pipes offer the same capability themselves, so that a machine can eject chemicals into a Fluid Insertion
Pipe.

## Inside a pipe

Each pipe has a chemical tank beside each of its fluid tanks, so a fluid that nobody wants does not hold
up a chemical, or the other way round.

Between pipes, a chemical travels in a fluid container item, like a fluid.

## Nothing is lost

This holds for fluids as well, which used to be destroyed in most of these cases.

| What happens | What the content does |
| --- | --- |
| No pipe wants it, or its target is full or gone | It is kept inside the pipe it is in, saved with the world, and sent on when a pipe wants it |
| A supplier pipe holds something it wants itself | It goes into the tank as soon as there is room, in parts if need be, up to the amount the pipe is set to, and counts as stock until then |
| The world is reloaded | What travels, waits or is held in a pipe is loaded again |
| An order is cancelled | What was not sent stays in the tank; what is on its way is kept as above |
| The pipe is broken | It drops as filled fluid containers, one for each fluid or chemical |

A filled container that was dropped is emptied by using it on a tank, a machine or a pipe that accepts
its content. It is used up when it is empty. It cannot be used as an ingredient while it is filled.

### Radioactive chemicals

Nuclear waste and the other radioactive chemicals are never put into an item. When a pipe that holds
some is broken, it is released as radiation at that place, as with Mekanism's own tubes and tanks. With
radiation turned off in Mekanism's config it is discarded there, also as Mekanism does. In every other
case the pipe holds on to it.

Which blocks accept radioactive chemicals is decided by Mekanism: a Chemical Tank refuses them and a
Radioactive Waste Barrel accepts them.

## Crafting and AE2

Chemicals as the product of a crafting pipe, AE2 crafting and AE2 storage through Applied Mekanistics came with
0.0.1.8, see [ae2-fluids.md](ae2-fluids.md).

## Tests

`gradlew runGameTestServer` runs the chemical tests with Mekanism in place. With `-PwithoutMekanism` the same
command leaves Mekanism out, which shows that the mod loads and works without it. `-PwithoutAppMek` leaves out Applied Mekanistics only.
