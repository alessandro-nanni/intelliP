# TODO

Model tags: `Haiku` trivial edits, `Sonnet` bounded features in the existing MVP structure, `Opus` new subsystems with real design.

## Missing features

- [ ] **Basic git integration** `Opus`
- [ ] Structure previewer
- [ ] Ogg sound player

## Quality of life

### Editor

- [ ] Something to help navigating big json files, hide some stuff? Not sure
- [ ] Better interface for sounds.json
- [ ] Interface similar to lang table but for scores
- [ ] Autosave?

### Explorer


### Minecraft integration


### Settings

- [x] Project settings (change version, link world, ...), editable and settable after project creation. `Opus`
- [x] Settings to see all keyboard shortcuts and customize them

### Window and UI

- [ ] Recent Projects

### Minecraft Default assets/data
- [ ] Browse minecraft's default assets (data/json) be wary of number of assets

### Overlays
- [ ] What the hell is an overlay

### Language files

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
- [ ] Fix any lag issues with big lists of UI elements, HTML components, non lazy lists...
- [x] Hyperlinks are still not detectable everywhere. Wherever a data resource is expected, a hyperlink should be there. Examples include mob death loot table in their data, im sure there are plenty of other cases. Still, these shoulnt be harcoded
- [x] Fix red error line sometimes flashing at the bottom of the code editor when there is erroneous syntax
- [x] Autocomplete not showing any suggestions unless you provide the first letter