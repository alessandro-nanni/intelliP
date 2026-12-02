# TODO

Model tags: `Haiku` trivial edits, `Sonnet` bounded features in the existing MVP structure, `Opus` new subsystems with real design.

## Missing features

- [x] **Editor tabs**: draggable tabs for open files. Right-click menu: Close All, Close Others, New File, ... `Sonnet`
- [ ] **PNG editor** `Opus`
- [x] **CI/CD pipeline** to build the jar and wizard (@package.ps1)
- [ ] **Basic git integration** `Opus`
- [x] **Find and replace**
    - [x] In the current file (`Ctrl+F`) `Sonnet`
    - [x] Across the project (`Ctrl+Shift+F`) `Sonnet`
    - [x] Search by file name (`Ctrl+Shift+N`)
- [x] **Blockbench Integration**: a webapp integration like misode `Opus`
  - Text | Split | Blockbench for `assets/<ns>/models/**.json` only; textures load from the resource packs and painted ones are saved back.
  - Open: vanilla textures and `parent` models are not resolved (Blockbench shows only the file's own elements); `.bbmodel` not offered.

## Quality of life

### Editor

- [x] Typing `this` in a function argument, then `Tab`, replaces the text with the current function's location. `Sonnet`
- [x] Typing `/blah` then `Tab` creates a sibling function of the current one (named `blah.mcfunction`). `Sonnet`
- [x] `Ctrl+click` on a function that does not exist prompts to create it. `Sonnet`
- [ ] Something to help navigating big json files, hide some stuff? Not sure

### Explorer
 
- [x] Show resource folder names that do not match real data pack or resource pack folders in *italic* (for example `lot_tables`, `advencementS`), to help prevent misspellings. `Sonnet`
- [x] Use different folder icons per resource type (chest for loot tables, ...). `Haiku`

### Minecraft integration

- [x] Buttons and hotkeys for `/reload` and for reloading resource packs.

### Settings

- [x] Settings for the default theme and the sidebar indentation amount. `Sonnet`
- [ ] Project settings (change version, link world, ...), editable and settable after project creation. `Opus`
- [x] Word Wrapping 
- [ ] Settings for keyboard shortcuts/custom mapping

### Window and UI

- [x] Maximize the window by default. `Haiku`
- [x] Change the misode editor toggle buttons to icons. `Haiku`

### Language files

- [x] Better lang file UI: `Opus`
  - [x] Translation table for all languages (default `en_us`), like other json files, a toggle at the top to switch between raw view, and a table (encompasses all json in lang) .
  - [x] Highlight missing translations.
  - [x] `Ctrl+click` on a missing translation prompts to add the default `en_us` value.

### Python runner

- [ ] Register python files to be ran to generate files `Sonnet`
    - [ ] Running should be relative to project root
    - [ ] On screen button to run all of them
    - [ ] Can be configured to run before reloading datapacks and resourcepacks

### Image editor
- [ ] An option to save palettes to the project, and load certain ones (ie. a brass palette)
- [ ] A small preview of the image zoomed out
- [ ] Spritesheet outside of resourcepack, with the option to select squares, assign them file destinations, and a button to cut them out and put them in the destination folder

### CI/CD

- [ ] Prompt an automatic pipeline to package resourcepack and datapack as zip folders on release 

## Bugs

- [ ] Why is it saying minecraft 26.3 when im on 26.4 pre-2. Where is this stored? Was it mistakenly specified when creating project? `Sonnet`
  - Not stored in the project: `intellip.minecraft.version` defaults to `latest-release`, resolved at startup (26.3); a pre-release is never the latest release. Decide where the version should come from: the project's creation version, or the running game (the console already reads "Minecraft 26.4 Pre-Release 2").
- [x] Wizard built from CI/CD isn't working
- [x] Issues with mouse and keyobard focusing after using misode website. Mouse disappears
- [ ] Fix any lag issues with big lists of UI elements, HTML components, non lazy lists...