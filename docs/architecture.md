# CivSim architecture: engine ↔ Minecraft game

Last checked against the code: 2026-12-13, commit `65ae803`.

## Big picture

CivSim is two programs in one repo that talk only through batches of fixed-size messages. The engine is a C++ shared library that owns every rule and all simulation state. The mod is a NeoForge Java mod that owns everything Minecraft: world reads, blocks, entities, players, commands and the HUD.

```mermaid
flowchart LR
    subgraph Mod["Mod: Java, server thread, ticks"]
        direction TB
        F["Feature classes<br/>land, watched, materialize, status,<br/>commands, Civilizations, RulerNotices"]
        X["EngineExchange<br/>queue() fills the inbound batch<br/>receive() routes each outbound kind"]
        J["Engine.java<br/>struct layouts and method handles<br/>checks version and sizes on load"]
        F <--> X <--> J
    end
    subgraph Eng["Engine: C++, own thread, steps"]
        direction TB
        S["Simulation<br/>all rules and all state<br/>handle_inbound, then advance"]
        T["Engine (tick thread)<br/>one step every 50 ms at normal speed<br/>holds the inbound and outbound queues"]
        C["C interface<br/>civsim_engine.h, civsim_engine.cpp<br/>exceptions become a code + last_error"]
        S <--> T <--> C
    end
    J <-- "exchange, once per tick" --> C
```

Orders and world facts travel down the mod column, across the one call, and up to the Simulation; reports and the Watched view travel back the same way.

The engine never calls the mod and never sees Minecraft. The mod decides no rule, but it does estimate Land: trees per Land cell come from biome constants in `WorldGenerationLand` (12 jungle, 8 forest or taiga, 0 elsewhere), not from counting blocks. Both facts come from ADR 0001 (native engine, coarse boundary) and ADR 0002 (Foreign Function & Memory API against a plain C interface).

|  | Engine (`engine/`) | Mod (`mod/`) |
| --- | --- | --- |
| Language | C++20, built by CMake | Java 25, NeoForge |
| Owns | Civilizations, Citizens, Plots, Stock, Land as numbers, the calendar, AI Ruler decisions | Who each Ruler is, Start Site finding, Materializing, Citizen models, commands, status overlay |
| Runs on | Its own thread, one step every 50 ms at normal speed | The server thread, one tick every 50 ms |
| Saves to | `<world>/civsim/engine.txt` | Minecraft SavedData in the Overworld |
| Tested by | `engine/harness/harness.cpp` through the same C interface, no JVM | NeoForge game tests in `mod/src/gametest` |

The shared artefacts are the C header `engine/include/civsim_engine.h`, its hand-written mirror `Engine.java`, and the data files in `engine/data/` (`goods.txt`, `plots.txt`, `caravan.txt`) that the engine reads; the mod reads the Goods names and each Plot kind's name and footprint.

One fact is duplicated with nothing checking it: the house's block shape. The mod's `HouseShape` edges must fit inside the house footprint in `plots.txt`.

## Engine workflow: one step

The engine advances in fixed steps on its own thread (`Engine::run` in `engine/src/engine.cpp`), independent of how often the mod exchanges. A step is the engine's unit of time; a tick is the server's. The mod sets both numbers when it starts the engine: one step every 50 ms and 1,200 steps per calendar day (`EngineExchange`).

Each step does this, in order (`Engine::step`, then `Simulation::advance` in `engine/src/simulation.cpp`):

1. Take every inbound message queued since the last step.
2. Handle them in arrival order through `Simulation::handle_inbound`: found a Civilization (its Caravan becomes a Cleared Stockpile at the Settlement holding the Caravan's Goods, and an AI Ruler gives its orders through the same `set_job_citizens` and `place_plot` a player's orders use), remember a Land cell, set Job counts, mark a Plot, answer a report request, take in watcher positions. An order that breaks a rule is answered with an `ORDER_REFUSED` message, not an error.
3. If a save file was just loaded, ask again for any Land the Civilizations are missing.
4. For each Civilization, in id order:
    1. If a full set of watcher positions arrived, recompute whether it is Watched and emit `CIVILIZATION_WATCHED` on a change.
    2. Advance every Citizen one step of its task state machine (`advance_citizen`); an idle Citizen picks its next task in `choose_task`.
    3. Tell the Ruler once when wood gatherers have nowhere to store (`RULER_TOLD`).
    4. If it is Watched and watcher positions arrived this step, emit its Citizens, Plots and harvested Land cells.
5. Append everything emitted to the outbound queue and count the step.

Three rules hold the loop together:

- **Watched changes cost, not rules.** A Watched Civilization's Citizens walk 0.25 blocks per step; an unwatched one's walk is reduced to a count of steps. Labour runs the same either way.
- **A failed step stops the engine.** Any exception inside a step is logged to stderr and stored; the next exchange returns it and the mod throws. A malformed batch is rejected inside the exchange call instead and the engine keeps running; the mod throws either way.
- **Pause, resume and speed are host calls, not messages.** `civsim_engine_pause`, `resume`, `set_step_nanoseconds` and `save` act directly on the tick thread. `step_while_paused` exists for the harness only; the mod does not bind it.

## Engine code structure

The engine is a handful of source files in three layers: a C surface, a thread and mailbox, and the rules. Only the rules layer knows what a Civilization is.

| File | Layer | Responsibility |
| --- | --- | --- |
| `include/civsim_engine.h` | C surface | The whole contract: message kinds, payload structs, enum values, host functions, interface version (15) |
| `src/civsim_engine.cpp` | C surface | Holds the one running `Engine`, turns exceptions into an error code plus `civsim_engine_last_error`, exports one size function per struct |
| `src/engine.cpp`, `engine.h` | Thread and mailbox | The tick thread, step timing, pause and speed, inbound validation, the two pending queues, save orchestration, the calendar |
| `src/message_batch.h` | Thread and mailbox | `MessageBatch::append`: header plus payload bytes |
| `src/simulation.cpp`, `simulation.h` | Rules | All state and all rules: `handle_inbound`, `advance`, `save_state`, `load_state` |
| `src/data_files.cpp` | Rules | Reads `goods.txt` into the Goods catalogue, `plots.txt` into the Plot kind catalogue, and `caravan.txt` into the Caravan's Settlers and Goods |
| `src/save_file.cpp` | Rules | Line-per-field text writer and reader with a format version (5) |
| `harness/harness.cpp` | Test | 21 named scenarios run by ctest, driving the DLL exactly as the mod does |

### State the Simulation holds

- `land`: a map from Land cell coordinates (16-block cells) to biome, ground height, trees left and trees harvested. Filled lazily by the mod's answers.
- `civilizations`: a vector; a Civilization's id is its index.
- Per Civilization: Settlement position, `citizens`, `plots`, whether it is Watched, whether an AI Ruler leads it.
- Per Citizen: position, Job, task, what it carries, destination, the Plot it works on, the holder it fetches from or stores into.
- Per Plot: its Plot kind (a pointer into the Plot kind catalogue), position, clearing labour, Goods delivered per Goods id, build labour, and for a kind with a capacity its Stock per Goods id.
- `watchers`: the last complete set of player positions.

Ids are vector indexes everywhere: Civilization id, Citizen id, Plot id, Goods id. Nothing is ever removed, so ids stay stable.

### Where the rules live today

Plot kind facts (footprint, clearing labour, build labour, Goods needed per Goods id, Stock capacity) come from `plots.txt`; a kind's id is its line position. A kind with a capacity is a Stockpile; a kind with build labour is built once Workers have fetched every Goods it needs from Stockpiles. The engine finds the AI Ruler's house and the Caravan's Stockpile by the names `house` and `stockpile`. Other rule constants (Territory radius 4 cells, Watched distance 192 blocks) are `constexpr`s at the top of `simulation.cpp`. Jobs and tasks are integer `#define`s in the header, switched on in `advance_citizen` and `choose_task`.

## The seam: one exchange per server tick

The mod and the engine are two loops that swap mailboxes. Once per server tick the mod calls `civsim_engine_exchange`: it hands over every message queued since the last tick and takes whatever the engine has emitted. The call never waits for a step, so an answer arrives at least one tick after its question.

### Mod side, in tick order

1. **Tick start.** `Watchers` queues every Overworld player's position. `LandRequests` queues up to 81 Land cell answers read from world generation.
2. **During the tick.** Commands and the caravan item queue orders through `EngineExchange.queue`.
3. **Tick end.** `EngineExchange.onServerTick` exchanges, then walks the outbound batch and hands each message to the one receiver registered for its kind.
4. **After dispatch.** Every 5 ticks `CivilizationStatusBroadcast` queues report requests; they ride the next tick's exchange.

When the server is about to stop ticking because it is empty, the mod pauses the engine and resumes it on the next tick.

### The three classes that are the boundary

- `Engine.java` mirrors the header by hand: message kinds, enum values, one `StructLayout` per payload, one method handle per host function. `Engine.load` refuses a library whose interface version or any struct size differs.
- `EngineExchange.java` owns the two 64 KiB batch buffers. `queue(kind, layout)` returns a zeroed payload to fill; `receive(kind, layout, receiver)` registers the single receiver of an outbound kind. A kind with no receiver throws.
- `CivSim.java` is the wiring list: it constructs the exchange and calls each feature's `register`.

### Mod packages

Only the root package and four feature packages touch the exchange. Everything about choosing where to found reaches the engine through one method, `Civilizations.found`.

| Package | What it does | Reaches the engine through |
| --- | --- | --- |
| `civsim` (root) | The boundary classes, `Civilizations` and Rulers, `RulerNotices`, debug commands | `queue` and `receive` directly |
| `land/` | Answers Land requests from world generation | `LAND_REQUEST`, `LAND_CELL` |
| `watched/` | Sends player positions; shows Citizen models | `WATCHERS`, `WATCHED_CITIZEN`, `CIVILIZATION_WATCHED` |
| `materialize/` | Clears Plots, places house blocks, removes harvested trees | `WATCHED_PLOT`, `HARVESTED_LAND_CELL` |
| `status/` | Builds status lines on the server and sends them to the client overlay | `Civilizations.requestReport` |
| `startsite/` | The Start Site Finder: Regions, Surveys, Constraints and Scores from Datapack JSON | Nothing; its result is passed to `Civilizations.found` |
| `caravan/` | The caravan item a player uses to found a Civilization | `Civilizations.found` |
| `scenario/`, `mixin/` | The two-rivals scenario, its client setup and mouse hook | `Civilizations.found` |

### Messages into the engine

| Kind | Sent by | Meaning |
| --- | --- | --- |
| `CALENDAR_REQUEST` | `EngineExchange`, first in every batch | Ask for the current day |
| `FOUND_CIVILIZATION` | `Civilizations.found`, called by the caravan item, `FoundRivalCommand`, `TwoRivalsScenario`, `DebugCommands` | Found a Civilization at a Start Site, led by a player or an AI Ruler |
| `LAND_CELL` | `land/LandRequests` | One Land cell as world generation would make it |
| `SET_JOB_CITIZENS` | `WoodGatherersCommand` | Order: how many Citizens work a Job |
| `PLACE_PLOT` | `PlotCommands` | Order: mark a house or Stockpile Plot |
| `CIVILIZATION_REQUEST` | `Civilizations.requestReport` | Ask for one Civilization's full report |
| `WATCHERS` then `WATCHER` × n | `watched/Watchers`, every tick | Where players are; also the pulse that pulls the Watched view |

### Messages out of the engine

| Kind | Received by | Meaning |
| --- | --- | --- |
| `CALENDAR` | `EngineExchange` | Current day |
| `LAND_REQUEST` | `land/LandRequests` | A rectangle of Land cells the engine needs |
| `CIVILIZATION`, then `GOODS_STOCK`, `CITIZEN`, `PLOT` rows | `Civilizations` | One report, assembled into a `CivilizationReport` and handed to whoever asked |
| `ORDER_REFUSED`, `RULER_TOLD` | `RulerNotices` | Told to the Ruler: chat for a player, the log for an AI Ruler |
| `CIVILIZATION_WATCHED` | `watched/CitizenModels` | A Civilization became Watched or stopped being Watched |
| `WATCHED_CITIZEN` | `watched/CitizenModels` | Where to show a Citizen's model |
| `WATCHED_PLOT` | `materialize/Plots` | Clearing and building progress to Materialize as blocks |
| `HARVESTED_LAND_CELL` | `materialize/HarvestedTrees` | Trees to remove from a Land cell |

### Patterns the messages follow

- **Order.** `SET_JOB_CITIZENS` and `PLACE_PLOT` are fire and forget; the engine answers only when it refuses.
- **Founding.** `FOUND_CIVILIZATION` is always answered with a `LAND_REQUEST` and a full report. That report is how the mod learns the id the engine assigned, matched by Settlement position.
- **Request and report.** The mod asks; the engine answers with a header row carrying counts, then that many detail rows. `Civilizations` matches reports to requests by arrival order.
- **Engine asks the world.** The engine emits `LAND_REQUEST`; the mod answers over the following ticks. The engine works with whatever Land it has so far.
- **Watched stream.** Unrequested, sent only for Watched Civilizations, at most once per server tick whatever the engine speed.
- **Materialize is idempotent.** The engine sends totals (labour done, trees harvested), never deltas. The mod stores how much it has already Materialized and applies the difference once the chunks are present.

## Saving and loading

Each side saves its own state to its own place, and the mod reconciles the two on server start.

| What | Where | Written by |
| --- | --- | --- |
| All simulation state: step count, Land, Civilizations, Plots, Citizens | `<world>/civsim/engine.txt` | `Simulation::save_state`, through `civsim_engine_save` |
| Who rules each Civilization (player UUID or AI Ruler) | SavedData `civsim:civilizations` | `Civilizations` |
| Foundings ordered but not yet reported back | SavedData `civsim:pending_foundings` | `Civilizations` |
| How much of each Plot is already Materialized | SavedData `civsim:materialized_plots` | `materialize/Plots` |
| How many trees are already removed per Land cell | SavedData `civsim:materialized_harvests` | `materialize/HarvestedTrees` |

### Engine save

- **When.** Whenever Minecraft saves the Overworld, `EngineExchange.saveWithTheOverworld` calls `engine.save()`. The save waits for the step in progress, writes `engine.txt.unfinished`, then renames it over the save file.
- **Format.** One `name value` line per field, in a fixed order, starting with `civsim_save_format_version` (2). The reader checks every field name and a value range, and fails with file and line number.
- **Load.** `Engine`'s constructor loads the file if it exists, before the tick thread starts. A save written with a different Goods catalogue is refused.
- **Not saved.** Watcher positions and whether a Civilization is Watched; both are rebuilt from the first tick's `WATCHERS`.

### Reconciling on server start

The two saves are written at different moments, so `Civilizations.restore` compares them:

1. The mod's saved ids must be 0 to n-1 and no more than the engine loaded, or the server refuses to start.
2. A Civilization the engine has but the mod does not is adopted by matching its Settlement position to a pending founding.
3. Pending foundings left over never reached the engine and are ordered again.

## Adding a new system

A new system is a rule change in the engine, plus messages only where the mod must supply a world fact, take a Ruler's order, or show something. Start in the engine and its harness; touch the mod last.

### Decide which side it belongs on

| The new thing… | Goes in | Example today |
| --- | --- | --- |
| Changes what happens to a Civilization | Engine, `simulation.cpp` | Stockpile capacity, task choice |
| Is a decision a Ruler makes | Engine handler for an order message; the AI Ruler calls the same handler | `place_plot` |
| Is a fact about the Minecraft world | Mod answers an engine request | `LAND_REQUEST` and `LAND_CELL` |
| Is something a player sees | Mod receiver of an outbound message | `WATCHED_PLOT` to `materialize/Plots` |
| Is tuning data, not logic | A file in `engine/data/` | `goods.txt`, `plots.txt`, `caravan.txt` |

### Recipe: engine first

1. **State.** Add the fields to `Citizen`, `Plot`, `Civilization` or `Simulation` in `simulation.h`.
2. **Rules.** Add the behaviour to `advance` or `advance_citizen`, and the choice to `choose_task`.
3. **Save.** Write the new fields in `save_state`, read them in the same order with ranges in `load_state`, and bump `SAVE_FORMAT_VERSION` in `save_file.cpp`. A new task or Job also widens the range in `read_citizen`.
4. **Test.** Add a scenario to `harness.cpp`, its entry in the `TESTS` map, and its name to the `foreach` list in `engine/CMakeLists.txt`. Run `gradlew testEngine`.

A system that needs no new message stops here and already works for unwatched Civilizations.

### Recipe: one new message

Each message kind is edited in the same places. Inbound means mod to engine.

| Step | File | Edit |
| --- | --- | --- |
| 1 | `civsim_engine.h` | `#define CIVSIM_MESSAGE_…`, the payload struct (size a multiple of 8, explicit padding), its size function, and bump `CIVSIM_ENGINE_INTERFACE_VERSION` |
| 2 | `civsim_engine.cpp` | Define the size function |
| 3 | `engine.cpp` | `static_assert` on the struct; for inbound, a case in `expected_inbound_payload_size` |
| 4 | `simulation.cpp` | Inbound: a case in `handle_inbound` and its handler. Outbound: `outbound.append(…)` where the event happens |
| 5 | `Engine.java` | Kind constant, `StructLayout`, a `requireSameSize` line in `load`, and `EXPECTED_INTERFACE_VERSION` |
| 6 | A feature class in the mod | Inbound: `exchange.queue(kind, layout)` and set the fields. Outbound: `exchange.receive(kind, layout, receiver)` in a `register` method |
| 7 | `CivSim.java` | Call the new `register` |

An outbound kind with no receiver stops the server on first arrival, so steps 6 and 7 are not optional. Inside a handler, keep the existing convention: a Ruler's mistake is refused with `ORDER_REFUSED`, a mod bug throws.

### Smaller additions

- **New refusal or notice reason.** `#define` in the header, constant in `Engine.java`, a case in `RulerNotices`. Its `default` throws, so an unmapped reason fails loudly.
- **New Job or task.** `#define` in the header and `Engine.java`; cases in `advance_citizen`, `choose_task` or `set_job_citizens`; the save ranges; names in `DebugCommands`.
- **New Plot kind.** A line in `engine/data/plots.txt` (and `engine/harness/data/plots.txt` if a scenario needs it). It may need any Goods in the catalogue. Existing saves are refused once the catalogue differs. The mod clears its footprint as is; a kind that is built from blocks also needs its block shape in `materialize/Plots`.
- **New Goods.** A line in `engine/data/goods.txt`; its id is its line position. Add it to `engine/harness/data/goods.txt` too. Existing saves are refused once the catalogue differs.
- **New Land fact.** A field in `civsim_land_cell_message` on both sides, filled in `WorldGenerationLand.untouchedCell`, stored in `LandCell`, saved and loaded.

### Invariants a new task or Plot must keep

- **Classify the task** in `reserves_room_in_holder` and `works_on_a_plot`. They drive Stockpile room and save validation.
- **Move Citizens only through `has_reached_destination`.** It is what keeps Watched and unwatched runs equal.
- **Show it as totals.** Anything a player sees is emitted from `report_watched_civilization` as a running total, so the mod can Materialize late.
- **Conserve Goods.** Every Goods is in a Stockpile, a Plot or a Citizen's hands; a harness scenario checks this on every step.

## Friction to expect as systems multiply

The boundary scales well; the rules layer and the hand-kept mirrors are where the next systems will pinch. Each row is how the code stands today, not a proposal.

| Observation | Where | Bites when |
| --- | --- | --- |
| All rules and all state sit in one class and one 990-line file | `simulation.cpp` | Every new system adds cases to the same `advance_citizen` and `choose_task` switches and fields to the same structs |
| `civsim_plot_message` carries Goods delivered and required as totals over all Goods; a short Goods stalls with `TOO_FEW_GOODS` unless it is wood and trees can cover it | `plot_message_of`, `stall_reason_of` | A screen that shows which Goods a Plot still needs; a second gathered Goods |
| Rule numbers are `constexpr`; only Goods names and the Caravan are data | Top of `simulation.cpp` | Balancing, or a building list longer than house and Stockpile |
| The contract is written twice by hand, about seven edits per message | `civsim_engine.h` and `Engine.java` | Load checks the version and struct sizes only; swapped fields of equal size, or a mismatched enum value, pass unnoticed |
| Trees per Land cell are a biome estimate; the mod may find fewer real trees to remove than the engine harvested | `WorldGenerationLand`, `HarvestedTrees` | Any resource a player can count in the world |
| The save is positional with no migration: the reader accepts only the current format version | `save_file.cpp`, `load_state` | Any new saved field makes existing worlds fail to load |
| Ids are vector indexes and nothing is ever removed; the mod requires ids 0 to n-1 | `Simulation`, `Civilizations.restore` | Citizen death and Fallen Civilizations |
| The AI Ruler acts once: when its Civilization is founded | `let_ai_ruler_give_orders` | Any system an AI Ruler must keep managing |
| Territory is a fixed 9 by 9 Land cells around the Settlement | `territory_bounds_of` | The glossary's Territory grows with population |
| Reports are matched to requests by arrival order, and the status overlay requests a full report of every Civilization every 5 ticks | `Civilizations`, `CivilizationStatusBroadcast` | Many Civilizations or many Citizens; any second kind of request and report |
| Batches are 64 KiB each way: outbound overflow waits for the next tick, inbound overflow throws | `EngineExchange`, `Engine::exchange` | Many players, or a burst of orders in one tick |
| One engine per process | `running_engine` in `civsim_engine.cpp` | Running two worlds or parallel tests in one process |

Glossary terms with no code yet: Need, Farm, Soldier, Research Path, Satellite, Fallen Civilization. Each will arrive as a new system through the recipe above.

## Keeping this document current

This page describes the code after Goods delivery to Plots was generalized: interface version 15, save format version 5. Update it in the same change that makes it wrong.

| When this changes | Update |
| --- | --- |
| `CIVSIM_ENGINE_INTERFACE_VERSION` is bumped | The two message tables and the version above |
| `SAVE_FORMAT_VERSION` is bumped | Saving and loading, and the version above |
| A file is added under `engine/src/` or a package under `mod/` | Engine code structure, or the receiver column of the message tables |
| A `register` call is added to `CivSim.java` | The message tables |
| The order inside `Engine::step` or `Simulation::advance` changes | Engine workflow |
| A friction row is resolved | Delete the row |

Domain words are defined in `GLOSSARY.md`; the reasons for the native engine and the C interface are in `docs/adr/0001` and `0002`.
