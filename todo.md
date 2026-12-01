# TODO

## Missing features

- [ ] **Editor tabs**: draggable tabs for open files. Right-click menu: Close All, Close Others, New File, ...
- [ ] **PNG editor**
- [ ] **CI/CD pipeline** to build the jar and wizard (@package.ps1)
- [ ] **Basic git integration**
- [ ] **Find and replace**
    - [ ] In the current file (`Ctrl+F`)
    - [ ] Across the project (`Ctrl+Shift+F`)

## Quality of life

### Editor

- [ ] Typing `this` in a function argument, then `Tab`, replaces the text with the current function's location.
- [ ] Typing `/blah` then `Tab` creates a sibling function of the current one (named `blah.mcfunction`).
- [ ] `Ctrl+click` on a function that does not exist prompts to create it.

### Explorer

- [ ] Show resource folder names that do not match real data pack or resource pack folders in *italic* (for example `lot_tables`, `advencementS`), to help prevent misspellings.
- [ ] Use different folder icons per resource type (chest for loot tables, ...).

### Minecraft integration

- [x] Buttons and hotkeys for `/reload` and for reloading resource packs.

### Settings

- [ ] Settings for the default theme and the sidebar indentation amount.
- [ ] Project settings (change version, link world, ...), editable and settable after project creation.

### Window and UI

- [ ] Maximize the window by default.
- [ ] Change the misode editor toggle buttons to icons.

### Language files

- [ ] Better lang file UI:
  - [ ] Translation table for all languages (default `en_us`).
  - [ ] Highlight missing translations.
  - [ ] `Ctrl+click` on a missing translation prompts to add the default `en_us` value.

### Python runner

- [ ] Register python files to be ran to generate files
    - [ ] Running should be relative to project root
    - [ ] On screen button to run all of them
    - [ ] Can be configured to run before reloading datapacks and resourcepacks

## Bugs

- [ ] Why is it saying minecraft 26.3 when im on 26.4 pre-2. Where is this stored? Was it mistakenly specified when creating project?
- [x] Wizard built from CI/CD isn't working
- [x] Issues with mouse and keyobard focusing after using misode website. Mouse disappears 