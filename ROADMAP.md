# Roadmap

Our fork of [Logistics Pipes: Rerouted](https://github.com/Edivad99/Logistics-Pipes-Rerouted)
(itself a port of [RS485/LogisticsPipes](https://github.com/RS485/LogisticsPipes)) for our servers.
The full classic LP feature set stays; the work below adds to it.

| Line | Branch | Folder | Packs |
|---|---|---|---|
| NeoForge 1.21.1 | `main` | `logisiticpipes` | SlimePack |
| NeoForge 26.1 | `26.1` | `logisiticpipes-26.1` | PathOfImmortals, Douluo, DevouringStars |

New features are built on `26.1` first (it is the most complete branch upstream), then ported to `main`.
Fixes and features that are not specific to our servers are offered back upstream.

## How to use the new features

- **LP asks AE2 / RS**: a Provider Logistics Pipe on an ME Interface (or RS Interface) offers that network's
  stock to the LP network, and hands requests for things the network can craft to its autocrafting.
- **AE2 asks LP**: a Request Logistics Pipe on an ME Interface offers everything the LP network can supply
  or craft to the AE2 network. It shows as craftable in AE2 terminals; ordering it there makes the LP
  network deliver it into the interface, where the job picks it up.
- **Linked networks**: an Entangled block next to a routing pipe and bound to a routing pipe of another
  network joins the two, in any dimension; the far side needs the same, bound back. On 1.21.1, Quantum
  Entangloporters work too: one frequency per direction, each with an entrance next to a Basic Logistics
  Pipe (item side set to input) and an exit next to another (item side set to output).

## 0. Baseline

- [x] Both jars load on a dedicated server, a client joins, and a request pipe gets 16 items from a provider
      pipe through the request screen (2026-11-29, SlimePack and PathOfImmortals).
- [x] `686a9a543` on `main`: length prefixes read from packets are bounded (one packet could exhaust the heap).
- [ ] `dd47272f7` (dedicated server crashing at payload registration): `main` boots and plays on a dedicated
      server without it; check whether the bug exists there at all.
- [ ] Triage the rest of the commits `main` is behind `26.1`: port crash fixes and anything players hit.

## 1. Crafting across LP, AE2 and RS

| | `26.1` | `main` |
|---|---|---|
| LP -> AE2 crafting (provider on an ME Interface) | upstream | ported |
| AE2 -> LP (request pipe on an ME Interface; emitable items) | done | done |
| Loop safety (a request never goes back to the system that asked) | done | done |
| A shared store counted once (several interfaces, storage buses between AE2 networks) | done | done |
| Mixed chains (AE2 job -> LP crafting pipe -> ingredients from AE2 stock) | done | done |
| Bridged: two LP networks through one AE2 network; two AE2 networks through one LP network | done | done |
| LP -> RS crafting (provider on an RS Interface) | done | done |
| An RS network counted once | done | done |
| RS -> LP crafting | not done | not done |

GameTests: `main` runs 56: 17 for crafting across systems and the baseline, and 39 for fluids, power and recipes
(section 3).

Notes:
- AE2 networks joined by a Quantum Network Bridge or ME P2P are one grid to AE2, so they behave as one network.
  Through a storage bus, the reading network sees the other's stock but not its crafting (an AE2 rule).
- **RS -> LP is not done.** Refined Storage only takes craftable items from devices on its network (pattern
  providers); unlike AE2 it has no way for something outside the network to offer them. It needs a pipe that
  joins the RS network as an RS device. No pack uses RS yet.
- An order LP hands to RS is a task of its own for the whole amount, or is refused: orders for the same
  item do not share a task, and none is started in part.

## 2. Linked networks (remote systems)

| | `26.1` | `main` |
|---|---|---|
| Entangled link | done, 5 GameTests | done, no in-game test |
| Quantum Entangloporter link | no Mekanism for 26.1 | done, no in-game test |
| Link drops promptly when the far side goes (break, unbind, unload, frequency change); items stay safe | done | done |

The Logistics Inventory System Connector still needs a block both ends see as the same inventory, which
Entangled and the Entangloporter are not; the links above replace it for them.

Known limits: an item that reaches the near side after its link broke waits in the pipe's buffer for about a
minute, then is re-routed or dropped as LP does for any broken route. Cross-dimension links and real chunk
unloading are handled in code but not covered by GameTests.

## 3. Fluids and power on `main` (0.0.1.3)

| | `26.1` | `main` |
|---|---|---|
| Request, provider, supplier, satellite, insertion, extractor pipes | upstream | done |
| Basic Fluid Pipe and Fluid Terminus | upstream | done |
| Recipes for all fluid pipes and the RF Power Provider | upstream | done |
| Fluids of an AE2 or RS network counted once | see its own pull request | done |
| Fluid ingredient without a fluid satellite: the order is refused and says why | see its own pull request | done |
| Tanks that open only on the side facing the pipe | see its own pull request | done |

Known limits:
- Fluids that one AE2 network sees of another through a storage bus are counted twice when the pipes read both
  networks. Items are not.
- AE2 and RS cannot craft fluids for the pipes, nor ask the pipes for them.
- Chemicals (Mekanism) are not supported.

## Out of scope

- Routing through other mods' machines from their recipes without a crafting pipe per recipe.
- Keeping unloaded networks working.
