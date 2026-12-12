# CivSim

A simulation of rival civilizations that a player rules one of, played inside a Minecraft world.

## Language

**Civilization**:
A people and the single Settlement they live in, competing with other Civilizations for land and resources.
_Avoid_: Civ, town, colony, faction, empire

**Settlement**:
The one place a Civilization lives and builds, grown from its Start Site.
_Avoid_: Town, colony, village, city

**Citizen**:
One individually simulated person belonging to a Civilization.
_Avoid_: Villager, NPC, pawn, worker

**Settler**:
A Citizen travelling in a Caravan, before the Settlement exists.
_Avoid_: Colonist, pioneer

**Caravan**:
The group of Settlers that founds a Civilization at a Start Site, carrying the supplies it begins with; its journey is never shown, only its arrival.
_Avoid_: Expedition, founding party

**Fallen Civilization**:
A Civilization that has ended, because its last Citizen died or its Settlement was destroyed. The fall of one led by an AI Ruler sends out a Caravan to found a new, unrelated Civilization elsewhere.
_Avoid_: Dead civ, destroyed civ

**Claimed**:
The state of a Start Site once a Civilization has begun there; no Caravan is ever sent to it again, though another Civilization may later build on that ground.
_Avoid_: Taken, occupied, owned

**Satellite**:
A Civilization founded by another on ground it has taken, with its own Settlement, Citizens and Goods, tied to the parent that founded it.
_Avoid_: Colony, outpost, second town, vassal

**Research Path**:
The ordered steps a Civilization works through to unlock new buildings, Goods and jobs, advanced by its educated Citizens.
_Avoid_: Tech tree, progression, upgrades

**Job**:
A kind of work a Ruler sets a number of Citizens to; Citizens choose their own individual tasks within it.
_Avoid_: Profession, role, task

**Soldier**:
A Citizen whose Job is fighting, armed with Goods.
_Avoid_: Unit, troop, guard

**Ruler**:
Whoever leads a Civilization by organizing its work and placing its buildings: a player or an AI Ruler, with the same powers either way. A Ruler is not a Citizen.
_Avoid_: Leader, owner, king, commander

**AI Ruler**:
A Ruler that is not a player, leading any Civilization no player leads.
_Avoid_: Bot, NPC leader, computer player

**Goods**:
The things a Civilization gathers, makes, stores and consumes, drawn from the simulation's own catalogue rather than from Minecraft's items.
_Avoid_: Items, resources, materials

**Need**:
Something every Citizen must have: food, water, shelter and education.
_Avoid_: Stat, requirement

**Territory**:
The Land around a Settlement that its Citizens work; what lies inside belongs to that Civilization, and it grows as the population does.
_Avoid_: Claim, border, zone, region

**Start Site**:
A single world location where one Civilization begins.
_Avoid_: Spawnpoint, spawn, starting point

**Land**:
What is cheaply knowable about the ground around a Settlement without its blocks existing: biomes, heights and the resources they imply.
_Avoid_: Terrain data, world data

**Plot**:
The piece of ground a Civilization assigns to one building, decided before any of its blocks exist.
_Avoid_: Lot, footprint, tile

**Materialize**:
To make the Minecraft world match what a Civilization has already done there (buildings raised, resources harvested) once that part of the world is present.
_Avoid_: Spawn in, generate, sync

**Watched**:
The state of a Civilization while a player is near enough to see it; an unwatched Civilization follows the same rules with travel and labour reduced to elapsed time.
_Avoid_: Loaded, active, simulated
