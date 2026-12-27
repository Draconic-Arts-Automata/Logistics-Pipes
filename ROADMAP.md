# Roadmap

Logistics Pipes: Draconic Arts Edition is a changed version of
[Logistics Pipes: Rerouted](https://github.com/Edivad99/Logistics-Pipes-Rerouted), itself a port of
[RS485/LogisticsPipes](https://github.com/RS485/LogisticsPipes). The full classic feature set stays; the work below adds to it.
What has been added and fixed so far is in [CHANGES.md](CHANGES.md). This page is about Minecraft 1.21.1 with NeoForge.

## How to use the new features

- **AE2 or Refined Storage crafts for the pipes**: a Provider Logistics Pipe on an ME Interface (or RS Interface) offers that
  network's stock to the pipes, and hands requests for things the network can craft to its autocrafting.
- **The pipes supply AE2**: a Request Logistics Pipe on an ME Interface offers everything the pipes can supply or craft to the AE2
  network. It shows as craftable in AE2 terminals; ordering it there makes the pipes deliver it into the interface, where
  the job picks it up.
- **Fluids and chemicals with AE2**: a Fluid Provider Pipe and a Fluid Request Pipe on an ME Interface do the same for
  fluids, and with Applied Mekanistics for Mekanism's chemicals. See [docs/ae2-fluids.md](docs/ae2-fluids.md).
- **Linked networks**: an Entangled block next to a routing pipe and bound to a routing pipe of another network joins the two, in
  any dimension; the far side needs the same, bound back. Quantum Entangloporters work too: one frequency per direction,
  each with an entrance next to a Basic Logistics Pipe (item side set to input) and an exit next to another (item side set to
  output).

## Where things stand

| | State |
|---|---|
| Crafting ordered from AE2, and by AE2 from the pipes: items, fluids, chemicals | done |
| Item crafting ordered from Refined Storage | done |
| Item crafting ordered by Refined Storage from the pipes | open |
| Fluid crafting with Refined Storage | open |
| All fluid pipes, the RF Power Provider and their recipes | done |
| Mekanism's chemicals in the fluid pipes, and as products of a crafting pipe | done |
| Linked networks over Entangled blocks and Quantum Entangloporters | done, without an in-game test |

## Open

- **Refined Storage ordering from the pipes.** Refined Storage only takes craftable items from devices on its network; unlike AE2 it
  has no way for something outside the network to offer them. It needs a pipe that joins the network as a device.
- **In-game tests for linked networks**, also across dimensions and with chunks that really unload.
- **The Logistics Inventory System Connector** needs a block both ends see as the same inventory, which Entangled blocks and the
  Entangloporter are not; the links above replace it for them.

## Known limits

- AE2 networks joined by a Quantum Network Bridge or ME P2P are one network to the pipes. Through a storage bus, the reading network
  sees the other's stock but not its crafting (an AE2 rule).
- Fluids that one AE2 network sees of another through a storage bus are counted twice when the pipes read both networks. Items are not.
- An order handed to Refined Storage is a task of its own for the whole amount, or is refused.
- An item that reaches the near side after its link broke waits in the pipe for about a minute, then is sent another way or dropped,
  as with any broken route.

## Out of scope

- Routing through other mods' machines from their recipes without a crafting pipe per recipe.
- Keeping unloaded networks working.
