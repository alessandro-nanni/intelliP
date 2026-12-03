# intelliP

A JetBrains-style IDE for Minecraft datapacks (and resource packs). Think of it as what the Spyglass VS Code extension does, but as its own desktop app with the IntelliJ look and feel.

It's a Java Swing app: FlatLaf for the Darcula / IntelliJ themes, RSyntaxTextArea for the editor, Spring Boot for wiring things together.

The big advantage from a Java based application: **the language support comes from the game itself**. No hand-written grammar, no language server. intelliP downloads the official server jar for your Minecraft version, runs Mojang's own data generator, and loads the resulting command tree into the real Brigadier parser. It even reads the game's bytecode (without running it) to learn what the reports leave out. So when a new snapshot drops, you get the new commands, registries and JSON fields without waiting for anyone to update a table.

## Release Downloads

https://github.com/alessandro-nanni/intelliP/releases either as a jar, or as an executable wizard for Windows.

## Running the source

You need JDK 25. Maven goes through the wrapper, no global `mvn` needed.

```powershell
./mvnw test
./mvnw spring-boot:run
```

Offline, using only the small bundled grammar:

```powershell
./mvnw spring-boot:run "-Dspring-boot.run.arguments=--intellip.minecraft.auto-generate=false"
```

Everything downloaded (server jar, reports, client jar) is cached under `~/.intellip/minecraft/<version>/`. Nothing from Mojang is ever committed or redistributed.

## Features

### Projects

- **New Project** wizard that sets up `datapack/` and optionally `resourcepack/` side by side, with an optional `git init`.
- **Pack formats come from the game**, read from `version.json` inside the server jar, so there is no table to keep updated. It writes the right `pack_format` or `min_format`/`max_format` for the version, and picks singular or plural folder names (`function/` vs `functions/`) to match.
- **Test world links**: the packs get symlinked into a world's `datapacks/` folder and into `resourcepacks/`, and added to `allowed_symlinks.txt`. They are real symlinks because Minecraft refuses junctions. On Windows without Developer Mode, all the links are created in one elevated PowerShell, so you only get a single UAC prompt.
- **Project settings** (`.intellip/project.json`): pick the Minecraft version and the test world per project. The IDE switches grammar when you open the project, tells you when a `pack.mcmeta` format doesn't match the version, and can fix it in one click. You can also link or unlink the test world from there.
- Reopens your last folder and the tabs that were open in it. Recent projects are one click away.

### Editor

- **Syntax highlighting from a real parse.** A word is only a command if Brigadier parsed it as one. Tokens (selectors, coordinates, NBT keys, resource locations, macros...) are colored. Errors show up as squiggles instead of red text.
- **Autocompletion** using Brigadier's own algorithm: commands, selectors and their arguments, registries, block states, item components, NBT keys, enum values, slots and more. Each suggestion tells you which argument node produced it. It also completes things from your own project (see below).
- **Diagnostics** for bad commands, warnings for the things the game accepts but ignores (unknown NBT keys, unknown item components, bad text component fields, with "did you mean" hints).
- **Selectors are checked like the game does**: `@a` where only one entity fits, `@e` where only players fit. This also makes ambiguous commands parse right, so `teleport @a ~ ~ ~` is a location and not a player called `~`.
- **Block states** from the game's `blocks.json`: `stone_stairs[facing=` completes the property values and flags typos, in commands and in JSON alike.
- **SNBT and text components** are parsed and checked against the game's own codecs, so `tellraw`, `give ... [custom_name=...]` etc get real validation. Text components also complete key by key, `translate` offers your lang keys plus vanilla's, and a `click_event` command is parsed as a real command (so it links and highlights its references too).
- **Item components** (`give @s diamond[...]`): names complete from the registry, values complete and validate following each component's codec, so `rarity=epik` or `max_stack_size=100` get a warning.
- **Inline values**: arguments that take an id *or* a value (`loot`, `item modify`, `execute if predicate`, `dialog show` ...) accept `{...}` inline and complete it with the same schema as the JSON file would.
- **Entity and block entity NBT** schemas are read out of the game's code, so `summon`, `data modify entity` and `block_state{...}` know which keys exist and what type they are. Keys the game only saves but never reads get flagged too.
- **Macros and mcfunction rules**: highlighted `$` macro lines, `$(name)` placeholders, and macro arguments completed inline.
- **Hyperlinks**: Ctrl+click a function, advancement, loot table, tag, translation key or asset reference and you jump to the file in your project. Link to a function that doesn't exist yet? Ctrl+click offers to create it. Ids hidden inside NBT link too.
- **Tracking across files**: objectives, tags, storages and macro parameters are collected from the whole project (functions *and* JSON text components). They get completed everywhere, Ctrl+click jumps to the definition, Alt+F7 finds usages, and an objective used but never created gets a warning.
- **JSON files** (advancements, recipes, loot tables, tags, worldgen, models, items,... ) get completion, validation, ranges, enum values and references. The schema is learned from the thousands of vanilla files plus the game's codecs, so it's never hand-written. Keys also show things like `since 26.3` or warn when something was removed in a newer version. More on that below.
- **Tabs like JetBrains**: drag to reorder, middle click to close, autosave when you leave a tab, new tabs open next to the active one.
- **Find and replace**: Ctrl+F / Ctrl+R in a file, plus Find in Files (Ctrl+Shift+F) and Go to File (Ctrl+Shift+N) across the project, with regex, wildcards and fuzzy file name matching.
- Small helpers: pressing Tab on `this` in a function argument fills in the open function's id, and `/name` becomes a sibling function (created if missing).

### JSON, the long version

Mojang ships no JSON schema, so intelliP builds one per version and caches it:

- **Learned from vanilla**: every vanilla data file and resource pack asset gets merged into a shape per kind, and each string is matched against registries and vanilla resources to find out what it refers to.
- **Filled in from codecs**: the game's `RecordCodecBuilder`s, `dispatch` codecs and registrations add everything vanilla never writes: optional fields, every `type` of a dispatching object (`{"type": "minecraft:add"}` in a float provider is the float provider one, at any depth), number ranges from `validate` lambdas, enum names.
- **Resource packs too**: models, item models, blockstates, atlases, equipment, fonts, post effects... read from the client jar, including the client-side "registries" the game keeps in id mappers (item model types, select properties, special renderers). Textures named by convention (equipment layers, particles) are found automatically, and model texture variables (`#layer0`) complete along the `parent` chain.
- **Nice details**: blockstate `variants` keys complete as state strings of the file's block, advancement `requirements` complete the file's own criteria, every `components` object completes every data component (not only those some vanilla file happened to use).
- **Tested against the game**: an audit diagnoses every vanilla file (8000+ for 26.3) and expects zero warnings, and a coverage audit rebuilds vanilla content through completion alone, so a field the IDE can't offer shows up as a failing test.

### Project explorer

- Behaves like VS Code's explorer, kept in two-way sync with the disk (including outside changes).
- Create, rename, delete to trash, drag and drop to move, drop files in from outside.
- Datapack and resourcepack show as separate sections with their own tabs.
- File icons per type, and folder icons per resource kind (chest for loot tables, star for advancements, grid for recipes).
- Namespaces get a creeper icon and a bold name.
- Misspelled folders (`lot_tables`) show in italics, so you notice before the game quietly ignores them. Which folders are valid comes from the active version's data generator, so `functions/` on 1.21+ is flagged too.
- New file names get the right extension from the folder they live in, and `a/b/c.mcfunction` creates the folders on the way.

### Translations

- Open any `assets/<ns>/lang/*.json` and switch to **Table** mode: every key against every language, missing translations highlighted, filter to only missing ones.
- Ctrl+click on a missing cell to add the entry.
- Any `translate` key in a function or JSON file links to its lang entry, and if it doesn't exist yet the IDE offers to add it, from anywhere.

### All in one

- **misode generators**, embedded. For any JSON file misode has a generator for, you get **Text | Split | misode** and the two stay in sync. The project is mirrored into misode so its checker and worldgen previews know your own resources. The Chromium engine (~150 MB) is downloaded on first use.
- **Blockbench**, embedded. Resource pack models open in **Text | Split | Blockbench**, with their textures. Model edits flow back to the file, and textures you paint get saved back to the pack. Ctrl+S inside Blockbench saves the IDE's file instead of downloading one.
- **Pixel art editor** for PNGs, inspired by Aseprite:
  - pencil (with pixel-perfect mode), eraser, fill, eyedropper, line, rectangle select, magic wand, move, and mirror X/Y
  - layers, undo history, copy/paste, and a live preview you can zoom and pan
  - resizable side columns that never scroll, so it still fits on a laptop screen
  - images painted elsewhere (say, in Blockbench) reload when you switch back to the tab
  - a color panel with hue ring, RGB / HSV / HSL sliders, hex and shade strip
  - one palette per image, saved palettes you can load (Lospec `.hex`, GIMP `.gpl` and Paint.NET `.txt` supported)
  - sprite sheet slicing: draw slices on a grid and cut them out into separate PNGs
  - layers and palette live in a sidecar file, so the PNG stays a plain PNG
- **Minecraft log console**: a bottom tool window that follows `logs/latest.log` of any launcher. Filter by chat, info, warnings, errors and debug, with a text search. Ids in errors become links to your files, and "on line N" opens the function at that line. It pops open when it notices the game running.
- **Reload from the IDE**: `/reload` and F3+T buttons that type into the running game window for you (Windows), so you reload datapacks and resourcepacks without alt-tabbing. No mod needed, any launcher. It reads your keybinds from `options.txt`, closes open screens first and puts the pause menu back if it had to.
- Browse default assets (planned).

### Look and feel and settings

- Darcula by default, IntelliJ light and dark also available.
- Settings tab (Ctrl+Alt+S) with appearance, tree indent, soft wrap and a full **Keymap** page. Every action can be rebound, conflicts are flagged, and changes apply at once.
- Settings live in `~/.intellip/settings.json`.
