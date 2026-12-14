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
_Avoid_: Villager, NPC, pawn

**Settler**:
A Citizen travelling in a Caravan, before the Settlement exists.
_Avoid_: Colonist, pioneer

**Caravan**:
The group of Settlers that founds a Civilization at a Start Site, carrying the supplies it begins with; its journey is never shown, only its arrival, when it becomes the Settlement's first Stockpile, already Cleared and holding those supplies.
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

**Worker**:
A Citizen the Ruler has set to no Job, which is what every Citizen is by default; Workers Clear Plots, carry Goods to them and build.
_Avoid_: Jobless, idle, labourer, unemployed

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

**Stockpile**:
Ground a Ruler marks for storing Goods, usable once Citizens have cleared it; a Settlement's Goods are stored in its Stockpiles and nowhere else.
_Avoid_: Storage, warehouse, depot, stock (for the place)

**Stock**:
The amount of one Goods held in a Stockpile.
_Avoid_: Inventory, supply, stockpile (for the amount)

**Need**:
Something every Citizen must have: food, water, shelter and education.
_Avoid_: Stat, requirement

**Territory**:
The Land around a Settlement that its Citizens work; what lies inside belongs to that Civilization, and it grows as the population does.
_Avoid_: Claim, border, zone, region

**Start Site**:
A single world location where one Civilization begins.
_Avoid_: Spawnpoint, spawn, starting point

**Start Site Finder**:
The part of the mod that chooses Start Sites from the world's own generation, for players and AI Rulers alike.
_Avoid_: Spawnpoint generator, seed finder

**Origin**:
The position a Start Site is sought from, nearest first: where a player uses the caravan item, or where an AI Ruler's Caravan is sent from.
_Avoid_: Creation source, source

**Region**:
A fixed square cell of the world grid the Start Site Finder searches; each Region holds at most one Candidate Site. Unrelated to a Civilization's Territory.

**Coarse Spacing**:
The width, in blocks, of the square cells a Region's search takes one Sighting in, at each cell's centre, followed by a full Survey there if the Sighting passes.
_Avoid_: Coarse step, sample spacing

**Candidate Site**:
The location with the highest Site Score found in a Region that passes every Constraint, has no Biome Tie and reaches the Minimum Site Score, determined by the world seed, the Region, and the Constraints and Scores in force. It becomes a Start Site once Claimed. Only cell centres are judged, so a better location can exist between them and go unfound.
_Avoid_: Potential spawn, seed point

**Survey**:
What the world's own generation would produce at one location (the height of the solid ground, the sea level, the biome at the surface and the biomes beneath it), together with the location's position in its Region.
_Avoid_: Sample, probe, reading

**Sighting**:
The lighter reading taken to check quickly whether a location could be a Candidate Site, before a full Survey is needed: everything a Survey holds except the biomes beneath.
_Avoid_: Surface sample, coarse sample, partial Survey

**Surroundings**:
What the world's own generation would produce around a location (ground heights and biomes at other points), read by Constraints and Scores that judge more than the location itself. Read before any Settlement exists, unlike Land.
_Avoid_: Neighbourhood, area

**Biome Tie**:
Where the climate at a point lies exactly as close to two or more biomes, so the world's own generation could give it any of them. A Sighting or Survey with a Biome Tie, at the surface or beneath, can never lead to a Candidate Site.
_Avoid_: Ambiguous biome, biome boundary

**Constraint**:
A rule that disqualifies a location from being a Start Site outright (e.g. "not near an ocean"), judged from that location's Survey and, for some kinds, its Surroundings.
_Avoid_: Filter

**Score**:
One weighted measure, from 0 to 1, of how desirable a location is as a Start Site, judged from that location's Survey and, for some kinds, its Surroundings.

**Site Score**:
The weighted sum of every Score at a location, used to rank locations that pass every Constraint.
_Avoid_: Total score, fitness

**Minimum Site Score**:
The Site Score a Region's best location must reach to be its Candidate Site; a Region with none that high has no Candidate Site.
_Avoid_: Site filter, score threshold

**Built-in Constraints and Scores**:
The Constraints and Scores the mod ships with, in force in every world unless a Datapack replaces or turns them off.
_Avoid_: Defaults, base set

**Datapack**:
A set of Constraints and Scores a server admin layers over the Built-in ones: each entry adds a new one, replaces the Built-in one with the same ID, or turns one off.
_Avoid_: Pack, override

**Region Search**:
The record of how one Region's Candidate Site was chosen: every Sighting and Survey taken, which Constraint ruled each out, and each Site Score.
_Avoid_: Trace, debug info, search log

**Land**:
What is cheaply knowable about the ground around a Settlement without its blocks existing: biomes, heights and the resources they imply.
_Avoid_: Terrain data, world data

**Plot**:
The piece of ground a Civilization assigns to one building, Stockpile or Farm, decided before any of its blocks exist.
_Avoid_: Lot, footprint, tile

**Clear**:
To ready a Plot's ground for use by labour alone, removing what grows on it and levelling it; no Goods are spent or gained.
_Avoid_: Prepare, flatten, build (for a Stockpile or Farm)

**Farm**:
A Plot where Citizens in the farming Job grow food, usable once Cleared.
_Avoid_: Field, crops, plantation

**Materialize**:
To make the Minecraft world match what a Civilization has already done there (buildings raised, resources harvested) once that part of the world is present.
_Avoid_: Spawn in, generate, sync

**Watched**:
The state of a Civilization while a player is near enough to see it; an unwatched Civilization follows the same rules with travel and labour reduced to elapsed time.
_Avoid_: Loaded, active, simulated
