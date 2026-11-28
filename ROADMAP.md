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

## 0. Baseline

- [x] Both jars load on a dedicated server, a client joins, and a request pipe gets 16 items from a provider
      pipe through the request screen (2026-11-29, SlimePack and PathOfImmortals). `26.1` passes all 119 of
      upstream's GameTests; `main` has none (upstream wrote them after the split, on the newer GameTest API).
- [ ] Port to `main` the server fixes it lacks from `26.1`:
  - [x] `686a9a543` - length prefixes read from packets are bounded (one packet could exhaust the heap)
  - [ ] `dd47272f7` - dedicated server crashing at payload registration (`main` boots and plays on a dedicated
        server without it; check whether the bug exists there at all)
- [ ] Triage the rest of the 419 commits `main` is behind: port crash fixes and anything players hit.

## 1. Crafting across LP, AE2 and RS

Goal: one request is filled from whichever system can make each part, in either direction, including
through chains of linked systems.

Already in `26.1`: an LP request can hand a craft to an AE2 network found through an ME Interface
(`integrations/ae2/AECrafter`, behind `inventory/IExternalCrafter`); LP reads and inserts items and
fluids in AE2 and RS networks.

- [ ] **AE2 -> LP crafting**: everything LP can craft shows in AE2 terminals as craftable; ordering it
      there runs the LP craft and delivers into the ME network.
- [ ] **Loop safety**: a craft never bounces between systems (LP asks AE2 for X, AE2 asks LP for X, ...);
      what each side offers the other excludes what it only gets from that other side.
- [ ] **Mixed chains**: an LP crafting tree whose ingredients come partly from AE2 crafting, partly from
      RS crafting and partly from LP crafting pipes, with missing items reported per system.
- [ ] **Bridged systems**, with requests, crafting and stock counts right end to end:
  - LP -> AE2 -> AE2 -> LP: two LP networks joined through AE2 networks that are linked to each other
    (Quantum Network Bridge, ME P2P tunnel, or a storage bus on another network's interface).
  - AE2 -> LP -> AE2: two AE2 networks joined through an LP network.
  - In both, an item is counted once however many systems can reach it, and a craft is not bounced
    back into the system that asked for it.
- [ ] Port all of the above to `main` (AE2 versions for 1.21.1).

Refined Storage, lower priority (no pack uses it yet), after the AE2 work above:

- [ ] **LP -> RS crafting**: an `IExternalCrafter` for Refined Storage autocrafting, mirroring `AECrafter`.
- [ ] **RS -> LP crafting**: everything LP can craft shows in RS grids as craftable.
- [ ] The bridged and mixed cases above with RS in place of, or next to, AE2.
- [ ] Port to `main`.

## 2. Linked networks (remote systems)

Goal: separate LP networks - another base, another dimension - act as one, through dimensional storage.

Already in both branches: the **Logistics Inventory System Connector**. Connectors on the same channel
merge their networks' routing (`RouterManager` channel connections). Items cross by being put into an
inventory next to one connector and pulled out of an inventory next to the other, so the link needs a
block that both ends see as the same inventory (the old EnderStorage chests). **Entangled** (in every
pack) and Mekanism's **Quantum Entangloporter** (SlimePack) do not have one, so the connector cannot use
them.

`26.1` also has the model to follow instead: `integrations/tesseract/TesseractConnection`, a special
block entity connection that joins two pipes through a pair of linked Tesseracts as if they were
neighbors, handing each item's routing information to the far pipe.

- [ ] **Entangled link**: an Entangled block bound to (or next to) a routing pipe joins it to the pipe at
      the far end, across dimensions, on the `TesseractConnection` pattern.
- [ ] **Entangloporter link**: two Quantum Entangloporters on the same frequency join the pipes next to
      them the same way.
- [ ] Requests, crafting and the request table see the linked network's items.
- [ ] Losing the far side (its chunk unloads, the block is broken, the binding or frequency changes)
      leaves items safe and makes the other network unavailable, rather than routing into the void.
      Keeping the far side loaded stays out of scope.
- [ ] Port to `main` (1.21.1 has the connector but not the Tesseract link).

## Out of scope

- Routing through other mods' machines from their recipes without a crafting pipe per recipe.
- Keeping unloaded networks working.
