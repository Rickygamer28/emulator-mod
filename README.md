# HoennCraft 0.9 (NeoForge 1.21.1)

Loads your own Pokemon Emerald game file and builds Hoenn as a Minecraft dimension.
The mod contains nothing from the game itself.

## Build the mod
- Windows: double-click `build.bat`
- Mac or Linux: run `sh gradlew build`

The first build downloads Minecraft and NeoForge, so it needs internet and can take a while.
The finished mod is `build/libs/hoenncraft-0.9.14.jar`. Put it in your `mods` folder.

If the build fails, `build-log.txt` says why.

## Play
1. Put your Emerald `.gba` file in the `pokemon` folder inside your Minecraft folder.
2. Create a new world and set **World Type** to **Pokémon**.
3. Click **Create New World**. Choose the game, and then a save: a new game, or a `.sav` file from Emerald that is in the same folder. It is only read, never changed.

Or in any other world: press Esc and click **Load Pokémon**.

`/hoenn` goes to Littleroot Town and `/hoenn leave` goes back.

## The story
With the English Emerald file, its people, conversations, trainers, items, shops and wild Pokemon come to life too.
Press Esc and click **My adventure** to start. Pokemon and battles need these mods next to HoennCraft:
- Cobblemon 1.8 for NeoForge 1.21.1
- Kotlin for Forge 5

Right-click people, signs and items. Everybody on a server has their own story.
Without Cobblemon you can still walk around and talk to everybody.

Sneak in the deep sea to dive once you have HM08 and seven badges, and sneak again to come back up.
Progress is saved after every scene and when you leave the world.

The first time you are in Hoenn with a new version, it checks the whole story in the background and writes
`pokemon/selftest.txt`. That report only holds numbers, none of the game's texts or pictures, so it can go into a bug report.

## Your own models
Do you want a building or object to look better? Make it in [Blockbench](https://www.blockbench.net) and put the project
(`.bbmodel`) in `pokemon/models`. The mod writes a `readme.txt` there that explains the steps and says which files it used.
Its pictures in `pokemon/overview` show the name of every object, and an empty file `pokemon/models/starters.txt` makes the mod write a project to start from for each one to `pokemon/overview/models`.
Press F3 + T to see a change. Don't share the projects from `overview`: their pictures come from the game.

Not in yet: music, contests, Secret Bases and the Battle Frontier. Some scenes are simplified.
