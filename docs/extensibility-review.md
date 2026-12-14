# Extensibility review

Reviewed 2026-12-13 against commit `dca1bd7` (interface version 12, save format version 2).

Extensible here means: the next glossary system (Farm, Need, Soldier, Research Path) costs a few edits in a few files.

**First move:** changes 1 and 2 together. Today a new Plot kind touches about 11 places in 6 files. After them, a simple building is one data line plus its block shape in the mod.

## Already extends well: leave alone

- **Mod wiring:** `EngineExchange.receive`/`queue` plus one `register` call per feature. A kind with no receiver throws.
- **Goods and Caravan:** `goods.txt` and `caravan.txt` are already data.
- **Start Site rules:** Datapack JSON. The model for the rest.

## Changes, ranked

### 1. Plot kinds as a data file (done)

Done: `engine/data/plots.txt`, read by the engine and, for name and footprint, by the mod. Interface version 14, save format version 4.

- **Where:** constants at `engine/src/simulation.cpp:18-24`, `bounds_of` (:72), `read_plot` (:325), the kind check in `place_plot`, `mod/.../materialize/PlotGround.java:5`, `materialize/Plots.java:53`, `DebugCommands`.
- **What:** `engine/data/plots.txt`, loaded like `goods.txt`. The mod reads the same file, which removes the footprint typed twice today.

```
plot house     footprint -2 2 0 5   clearing 100  labour 200  needs wood 8
plot stockpile footprint -2 2 -2 2  clearing 100  labour 0    capacity 20
```

```cpp
struct PlotKind { std::string name; GroundBounds footprint; int32_t clearing_labour, build_labour, stock_capacity;
                  std::vector<int32_t> goods_needed_by_goods_id; };
GroundBounds bounds_of(const Plot& plot) const { return plot_kinds[plot.kind].footprint.shifted_by(plot.x, plot.z); }
```

- **Limit:** covers "deliver Goods, add labour, done" buildings. A Farm's food output is still a rule in code.

### 2. Goods-delivery tasks that work for any Goods (done)

Done: a Plot kind may need any Goods; `WALKING_TO_FETCH_GOODS` and `CARRYING_GOODS_TO_PLOT` fetch whichever it still needs. `civsim_plot_message` carries totals, and a short non-wood Goods stalls with `TOO_FEW_GOODS`. Interface version 15, save format version 5.


- **Where:** `Plot::wood_delivered`, `wood_still_to_fetch_for` (:818), `choose_task`, `advance_citizen`, `wood_delivered`/`wood_required` in `civsim_plot_message`.
- **What:**
  - `WALKING_TO_FETCH_WOOD` → `WALKING_TO_FETCH_GOODS`; `CARRYING_WOOD_TO_PLOT` → `CARRYING_GOODS_TO_PLOT`.
  - Citizens already record which Goods they carry, so this is mostly renaming.

```cpp
struct Plot { ...; std::vector<int32_t> goods_delivered_by_goods_id; };
int32_t goods_still_to_fetch_for(const Civilization&, int32_t plot_id, int32_t goods_id) const;
```

### 3. One table of facts per task (do when the third Job arrives)

- **Where:** the parallel lists in `reserves_room_in_holder` (:132), `works_on_a_plot` (:311), the save range in `read_citizen` (:346), task names in `DebugCommands`. Forgetting one is the invariant `architecture.md` warns about.

```cpp
struct TaskTraits { const char* name; bool reserves_room_in_holder; bool works_on_a_plot; };
constexpr TaskTraits TASK_TRAITS[] = { {"idle", false, false}, {"walking to trees", true, false}, ... };
```

- **Also:** split `choose_task` into one function per Job, and split the 990-line `simulation.cpp` by system (citizens, plots, land, watched, save). Neither changes behaviour.

### 4. Save migrations instead of refusing old saves (do before the first world worth keeping)

- **Where:** `engine/src/save_file.cpp:70` accepts only the current version, so every new field from 1–3 breaks existing worlds.

```cpp
int32_t labour_done = reader.version() >= 3 ? reader.read_int32("labour_done", 0, max) : 0;
```

### 5. Check the Java mirror of the header automatically (do when the next message is added)

- **Where:** `Engine.load` checks only version and struct sizes (`Engine.java:220`). Swapped fields or a wrong enum value pass. Each message costs about 7 hand edits.
- **What:** the engine exports a table of constants and field offsets; `Engine.load` compares them. The same table can give the mod task, Job and Plot names, removing the name `switch`es in `DebugCommands`.

```c
typedef struct civsim_constant { const char* name; int64_t value; } civsim_constant;
CIVSIM_ENGINE_API const civsim_constant* civsim_engine_constants(int32_t* count);
```

## Later, only when the system that needs it arrives

- **AI Ruler that keeps acting:** it only gives orders while it has no Plots (`simulation.cpp:424`). Needed for Farm or Need.
- **Ids that survive removal:** needed for Citizen death and Fallen Civilization.
- **Territory that grows with population:** needed for the glossary's Territory.
