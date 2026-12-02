# intelliP: a JetBrains-style IDE for Minecraft datapacks

intelliP is a desktop IDE for datapack developers, filling the same role as the Spyglass VS Code
extension. It is a Swing app with a JetBrains look: Spring for wiring, FlatLaf for the look and
feel, RSyntaxTextArea for the editor.

Three things matter most, in this order:

1. **The JetBrains look and feel**: FlatLaf Darcula / IntelliJ themes, with editor colors to match.
2. **Model-View-Presenter architecture**: passive views, presenters that hold no Swing types, and a
   pure-Java language core.
3. **Syntax highlighting and hyperlinks driven by the real Minecraft command grammar**: taken from the
   game itself, not hand-written and not supplied by a language server.

## Commands

```powershell
./mvnw test                 # unit tests (language core + presenters)
./mvnw spring-boot:run      # launch the IDE
./mvnw spring-boot:run "-Dspring-boot.run.arguments=--intellip.minecraft.auto-generate=false"   # offline, bundled grammar only
```

Requires JDK 25. Maven runs through the wrapper (`mvnw` / `mvnw.cmd`); do not assume a global `mvn`.

## Stack

| Concern            | Choice                                                                      |
|--------------------|-----------------------------------------------------------------------------|
| Language / build   | Java 25, Maven                                                              |
| DI, config, events | Spring Boot (`spring-boot-starter` only, **no web**), `headless(false)`     |
| Look and feel      | FlatLaf (`FlatDarculaLaf` default, `FlatIntelliJLaf` light)                  |
| Editor             | RSyntaxTextArea + AutoComplete (fifesoft)                                    |
| Command grammar    | Mojang Brigadier (`com.mojang:brigadier` from `libraries.minecraft.net`)    |
| JSON               | Gson (the same library Minecraft uses)                                      |
| Tests              | JUnit 5 + AssertJ (via `spring-boot-starter-test`)                          |

Do not add a second UI toolkit (JavaFX, Compose) or a second JSON library. New dependencies need a
reason written in the PR or commit.

## Where the language data comes from (no language server)

The Minecraft **server jar ships a data generator**. Running it with `--reports` writes:

- `reports/commands.json`: the complete Brigadier command tree for that exact version. It has every
  literal, every argument with its parser id (`brigadier:integer`, `minecraft:entity`,
  `minecraft:resource` …) and properties (`min`, `max`, `registry`, `amount` …), plus `executable`
  flags and `redirect`s.
- `reports/registries.json`: every static registry entry (items, blocks, entity types, sounds …).
- `reports/blocks.json`: block states and properties (completed and checked in `[ ]`, see Autocompletion).

Pipeline (`com.asdrucorp.intellip.minecraft`):

1. Resolve a version via `https://piston-meta.mojang.com/mc/game/version_manifest_v2.json`
   (`latest-release`, `latest-snapshot` or an explicit id).
2. Download that version's `server.jar` from the official URL in its version JSON and verify the sha1.
3. Run `java -DbundlerMainClass=net.minecraft.data.Main -jar server.jar --reports --output <dir>`
   as a **separate process** (we never load Minecraft classes into the IDE's JVM). Check the version
   JSON's `javaVersion.majorVersion` against the runtime first.
4. Cache everything under `~/.intellip/minecraft/<version>/`. Never commit or redistribute
   `server.jar`, `client.jar` or the generated reports.
5. Load `commands.json` into a real Brigadier `CommandDispatcher` (`CommandTreeLoader`). Brigadier then
   does the parsing, error positions and suggestion contexts exactly the way the game does.
6. **Read the game's code** for what the reports leave out (`language/bytecode`). The class files of the game jar are
   read as bytes with the JDK's class file API (`java.lang.classfile`, no dependency) and interpreted symbolically
   (`Interpreter`: each stack value is the expression that built it); nothing is loaded or run. `GameArguments` reads
   what each parser accepts, `GameCodecs` reads every `RecordCodecBuilder` and the codec each data pack registry loads
   with, `GameNbt` the NBT keys each entity and block entity reads and saves (cached as `entity-nbt.json`). Needs readable class names (26.1+ ships unobfuscated); older or missing jars give nothing and the IDE keeps its
   defaults. The classes are read once per start (~0.5 s, on the worker thread) and dropped after loading.
7. **The client jar** (`intellip.minecraft.client-jar`, on by default) is the official `client.jar` of the version JSON
   (sha1-checked, ~40 MB, once per version, cached as `<version>/client.jar`). It is the only source for resource packs:
   its `assets/` (`VanillaDataPack.assetFiles`, cached as `vanilla-assets.txt`) and its client classes, merged into the
   same `ClassIndex`. Offline before the first download, turned off or failed, resource packs fall back to guessing from
   folder names. `sounds.json`, sounds and most `lang` files are not in the jar (they live in the launcher's asset index).

Until generation finishes, or when it is disabled or fails, the IDE uses a **bundled fallback grammar**
(`src/main/resources/minecraft/fallback/commands.json` + `registries.json`). It is hand-written in
the *same format* as the generated report, so there is only one code path. Keep it small: it covers basic
commands only. Do not grow it into a hand-maintained copy of the game.

### commands.json quirks the loader must handle

- `redirect` is a path from the root (`["execute"]`, `["teleport"]`). Targets are pre-registered so
  cyclic redirects work.
- A redirect **to the root** is *not written* to the report. A non-executable node with no children and
  no redirect (`execute run`, `return run`) means "redirect to root".
- Parsers unknown to us must **never** break parsing. They fall back to `GreedyTokenArgument`, which reads
  up to the next top-level whitespace and balances brackets and quotes. New Minecraft versions add
  parsers all the time.

### mcfunction rules (keep in mind when touching the analyzer)

- One command per line; `#` starts a comment line; blank lines are fine.
- A leading `/` is an error inside functions.
- `$` at the start of a line marks a macro line (1.20.2+), with `$(name)` placeholders. It is highlighted
  lexically, not validated.
- A trailing `\` continues the line (1.20.2+). **Not supported yet**: it is planned for the analyzer, not
  the TokenMaker.

## Architecture: Model-View-Presenter

```
com.asdrucorp.intellip
├── IntelliPApplication       Spring Boot entry point (headless=false, no web)
├── IntelliPProperties        all intellip.* configuration (records with defaults)
├── app/                      IdeLauncher (opens the UI on the EDT), SwingUiExecutor, SpringAppLifecycle
├── minecraft/                MODEL: VersionManifestClient, DataGeneratorRunner, MinecraftDataService, events
├── project/                  MODEL: ProjectSearch, ProjectGenerator, PackMcmeta, PackFormats, MinecraftWorlds, PackLinker,
│                             GitInitializer, ProjectService, ProjectFiles, DirectoryWatcher
│                             (plain Java, wired in app/ProjectConfiguration)
├── misode/                   MODEL: MisodeGenerators (misode's config.json → generator per file), MisodeCatalog, JsonSync
│                             (plain Java, wired in app/MisodeConfiguration)
├── blockbench/               MODEL: ModelTextures (which files are models, their textures in, painted textures out)
│                             (plain Java, wired in app/BlockbenchConfiguration)
├── pixelart/                 MODEL: Pixels, Sprite (layers + palette, immutable), Layer, Selection, Palette, Raster (tools),
│                             History, Colors (HSV/HSL/hex/shades), PixelArtFiles (PNG + sidecar), PngCodec (port)
│                             (plain Java, wired in app/PixelArtConfiguration with app/ImageIoPngCodec)
├── gamelog/                  MODEL: LogTailer (PollingLogTailer), GameLogParser, LogEntry, GameSession, LogReference, GameOptions
│                             (plain Java, wired in app/GameLogConfiguration)
├── settings/                 MODEL: UserSettings, SettingsStore (~/.intellip/settings.json; plain Java, wired in app/SettingsConfiguration)
├── language/                 MODEL: CommandTreeLoader, McFunctionLanguageSupport, FallbackLexer (no Swing, no Spring)
│   ├── argument/             ArgumentTypeFactory + ArgumentType implementations for minecraft:* parsers, GameArgumentInfo
│   ├── bytecode/             ClassIndex, Interpreter (symbolic bytecode), GameArguments, GameCodecs, GameComponents, GameNbt: what the game jar's code says
│   ├── component/            ComponentInfo (what the text component codec accepts), ComponentChecker (SNBT tree → problems)
│   ├── snbt/                 SnbtDocument (tolerant parser), SnbtNode (tree with offsets)
│   ├── nbt/                  NbtType, NbtSchemas (+Codec: entity-nbt.json), NbtChecker (SNBT tree → warnings), NbtCompletion (keys at the caret, paths)
│   ├── json/                 JsonLanguageSupport, JsonDocument (parser), JsonLexer, JsonSchema(Builder/Codec), Shape
│   ├── lang/                 LangFile, LangDocument (smallest-edit writes), TranslationTable (resource pack lang files)
│   └── ...                   SemanticToken, TokenKind, Diagnostic, CompletionItem, LanguageSupport(Provider)
├── presenter/                MainPresenter, EditorPresenter, ConsolePresenter, view interfaces, UiExecutor, Debouncer, Theme
└── ui/                       VIEWS: MainFrame, FlatLafThemes
    ├── editor/               EditorTabsPanel (tab strip + one EditorPanel per tab), EditorPanel + RSyntaxTextArea
    │                         adapters (TokenMaker, CompletionProvider, DiagnosticsParser, CompletionCellRenderer, EditorTheme)
    ├── explorer/             ProjectTreePanel (the sidebar), InlineNameEditor, ExplorerIcons
    ├── console/              ConsolePanel (the Minecraft log tool window), ConsoleIcons
    ├── lang/                 TranslationPanel (the translation table of a lang/ folder)
    ├── search/               SearchDialog (Find in Files / Go to File window)
    ├── settings/             SettingsPanel (the Settings tab), SettingsIcons
    ├── browser/              BrowserPane (JCEF page + setup/message cards + focus handshake), ModeSwitch
    ├── pixelart/             PixelEditorPanel (the PNG editor tab): PixelCanvas, ColorPanel (ColorWheel, GradientSlider),
    │                         PalettePanel, LayersPanel, PixelArtIcons
    ├── misode/               MisodePanel (embedded Chromium showing misode) + /misode/bridge.js
    └── blockbench/           BlockbenchPanel (Blockbench's web app) + /blockbench/bridge.js
```

Presenters depend on `LanguageSupportProvider` (implemented by `MinecraftDataService`), not on the service
itself, so tests can pass a lambda.

Rules. These are hard constraints; check every change against them:

1. **Views are passive.** A view (`MainFrame`, `EditorPanel`) only renders what it is told and forwards
   user gestures to its `Listener`. No business logic, no service calls, and no Spring beans injected into
   views apart from other views.
2. **Presenters own behavior** and talk to the view only through its interface (`EditorView`, `MainView`),
   which lives in `presenter/`. Presenters must not import `javax.swing`, `java.awt` or `org.fife`. They
   can therefore be unit-tested with a fake view and a synchronous `UiExecutor`.
3. **The model knows nothing about UI.** `language/`, `project/`, `gamelog/` and `minecraft/` never import Swing, AWT, fifesoft
   or presenter types. `language/` is plain Java (no Spring annotations), so tests can build it with
   `new`. `minecraft/` may contain Spring `@Service`s.
4. **The language port.** Highlighting and completion run synchronously inside RSyntaxTextArea's paint
   and key pipeline, so they cannot round-trip through a presenter. Instead the presenter hands the view a
   `LanguageSupport`, a pure function object from `language/`, via `EditorView.setLanguageSupport`. The
   view's adapters (`McFunctionTokenMaker`, `McFunctionCompletionProvider`) call only that interface.
   Diagnostics are *not* computed by the view: the presenter computes them off the EDT and pushes them
   with `showDiagnostics`.
5. **Threading.** Swing objects are created and touched only on the EDT. Views are `@Lazy` beans
   resolved inside `SwingUtilities.invokeLater` (see `app/IdeLauncher`). Network, process and analysis
   work runs on executors. Presenters return to the UI through the `UiExecutor` abstraction, never
   `SwingUtilities` directly.
6. **Events.** Model-level changes (for example "Minecraft data reloaded") are Spring application
   events (`MinecraftDataChangedEvent`) that presenters listen to. Views never listen to Spring events.

## New Project

- File → New Project… opens `NewProjectDialog`, driven by `NewProjectPresenter`. The project folder is the
  repository root: `datapack/` and, optionally, `resourcepack/` side by side, plus an optional `git init`.
- **Pack formats come from the game**, never from a hand-written table: the `pack_version` in the
  `version.json` at the start of the server jar. `MinecraftVersionCatalog` reads `<cache>/<version>/version.json`,
  then a cached `server.jar`, then streams only the first entry of the official jar download, and caches the
  result. Formats ≥ 82 (data) / 65 (resource) get `min_format`/`max_format` as `[major, minor]`; older ones get
  `pack_format`. Data format ≥ 45 uses singular folders (`function/`).
- Test world links: `<world>/datapacks/<name>` and `<game dir>/resourcepacks/<name>`, where the game dir is the
  parent of the world's `saves/` folder (works for launcher instances too). Links must be **real symbolic
  links**: Minecraft rejects junctions in worlds ("Allowing Junctions is not supported") even when they are
  allow-listed, so never fall back to `mklink /J`. Without Developer Mode, Windows only lets administrators create
  symlinks, so `PackLinker` then creates all links in one elevated PowerShell (a single UAC prompt). Both pack
  targets are added to `allowed_symlinks.txt` (required since 1.20). Tests use `TestLinkers` and never elevate.
  Link and git failures are warnings, not errors.

## Settings

- The gear at the right of the title bar (after a glue in the embedded menu bar, so it sits next to the window buttons),
  File → Settings… or Ctrl+Alt+S opens the **Settings tab**. `SettingsPresenter` drives the passive `SettingsPanel`; changes
  apply at once (no Apply button) through `SettingsPresenter.Host` and are saved by `SettingsStore` to
  `intellip.ui.settings-file` (`~/.intellip/settings.json`). `intellip.ui.*` (theme, tree-indent, word-wrap) are only the
  defaults, also used by Restore Defaults. View → Theme goes through the same presenter, so it is saved too.
- Settings: theme (installed before the frame exists: `IdeLauncher` asks `SettingsPresenter.theme()`), project tree indent
  (pixels per level, `ProjectTreeView.setTreeIndent`, split over the tree UI's left/right child indents) and soft wrap
  (`EditorView.setWordWrap`, applied by `EditorPresenter` to every tab and new ones).
- The Settings tab is a **page** of `EditorTabsPanel`: page tabs follow the editors in the strip, are never reported to
  `EditorTabsView.Listener` (the presenter's active tab stays the last editor), and `MainFrame` swaps its editor card for
  the page's content (and hides the misode / Raw-Table switches) through `setPageHandler`. Selecting a file shows the editors
  again; closing the page shows the last editor.

## Project tree (explorer sidebar)

- On startup the IDE reopens the most recently opened folder and the editor tabs that were open in it, the active one
  last (`RecentFolders`, `~/.intellip/recent-folders.json`, `intellip.projects.reopen-last`); Open Folder… reopens that
  folder's tabs too. The bundled sample shows, in a tab of its own, only until the first file opens.
- Behaves like VS Code's explorer, driven by `ProjectTreePresenter` through the passive `ProjectTreeView`. File →
  Open Folder… or a new project sets the root. Clicking a file opens it in a tab (or selects its tab).

## Editor tabs

- One tab per open file, like JetBrains: `EditorPresenter` drives the passive `EditorTabsView` (`EditorTabsPanel`), which
  creates one `EditorView` (`EditorPanel`) per tab. The presenter's public methods (`text`, `save`, `goToLine`,
  `replaceText` …) act on the active tab; misode and the window title follow it through `DocumentObserver`.
- New tabs open right of the active one. Leaving or closing a tab saves it if modified (JetBrains-style autosave); a tab
  that cannot be saved stays open. Closing the active tab shows the one active before it.
- The tab strip carries no content (`JTabbedPane` tabs with `null` components): `MainFrame` lays it out above the
  editor/misode split, so the single misode browser stays put across tab switches.
- Tabs are draggable (`EditorTabsPanel.drag` moves the tab live, then `Listener.onTabMoved` reorders the presenter's
  documents; page tabs stay after the editors). The tab menu's New File… asks `ProjectTreePresenter` to create in the file's folder.
- Close button (Alt-click: close others), middle click, tab menu (Close, Close Other Tabs, Close All Tabs, New File…), Window →
  Close Tab (Ctrl+F4), Select Next/Previous Tab (Alt+Right / Alt+Left). Renames and moves update every affected tab;
  deleted files keep their text, marked "(deleted)".
- One debounced analysis job re-analyzes every tab marked stale, so switching tabs never drops a pending analysis.
- New File accepts `a/b/c.mcfunction` (folders are created on the way); a trailing `/` or `\` makes a folder. Names
  are checked against Windows rules on every OS (`ProjectFiles.validateNew`), live while typing. A file name without a `.`
  gets the extension its folder implies (`NewFileExtensions`: `function/` → `.mcfunction`, `structure/` → `.nbt`, other data
  folders → `.json`, `textures/` → `.png`, `sounds/` → `.ogg`), shown greyed in the name box; typing a `.` keeps the name as is.
- Folders have no expand arrows (`HandlelessTree`): a single click anywhere on the row opens or closes them. Files get an icon
  per type (`FileTypeIcons`, by extension). Folders get a colored icon with a symbol per resource kind (`FolderIcons`: chest
  for loot tables, star for advancements, grid for recipes …). `FolderKind.of(name, ancestors)` is pure: only folders below
  `data/<ns>/` or `assets/<ns>/` are recognized (plus `data`/`assets` themselves), sub folders keep the outermost kind
  (`worldgen/structure` is worldgen, `tags/item` is tags). The folder right below `data/` or `assets/` is a namespace: creeper
  face icon and a bold name. Unknown folders keep FlatLaf's plain folder. A folder right below a namespace that the game
  does not read, or with the wrong case (`lot_tables`, `advencementS`), is shown in *italic* (`FolderKind.isMisspelled`);
  deeper folders are free names. Below `data/` the game decides: `ProjectTreePresenter` hands the view the active version's
  `DataPackLayout.topFolders()` (`ProjectTreeView.setDataFolders`) on every grammar change, so new registries are never
  flagged and folders of another version (`functions/` on 1.21+) are. `FolderKind.BY_NAME` / `OTHER_KNOWN` only serve
  resource packs and the time before the grammar loads.
- Two-way sync: tree actions (create, rename, delete to trash, drag-and-drop move, external drops copy) change the
  disk, and `DirectoryWatcher` pushes outside changes back. Only folders the user expanded are listed and reported.
  On Windows the watcher uses one recursive `FILE_TREE` registration, because a handle per folder would stop Windows
  from renaming or deleting parent folders. Do not switch it to per-folder registration there.
- `ProjectFiles.delete` never follows symbolic links or junctions (pack links into worlds are junctions).
- The sidebar title is the project folder's name; the folder itself is not a row. With two or more packs (sub folders
  with `pack.mcmeta`, `assets/` = resource pack) and `intellip.explorer.pack-tabs` on, each pack is a section with a
  tab, and the header toggle switches back to the whole project. Each section keeps its own `JTree`, so expansion
  survives tab switches; revealing a file in another pack switches tabs.
- Hidden names come from `intellip.explorer.exclude`.

## Find and replace

- **In a file**: `Ctrl+F` (selection seeds the text), `Ctrl+R` (adds the replace row), `F3` / `Shift+F3`, `Esc`. `ui/editor/FindBar`
  sits above each `EditorPanel` and uses RSyntaxTextArea's `SearchEngine` (match case, words, regex, mark all). It only concerns
  its own text area, so it is view-local and has no presenter.
- **In the project / by file name**: Edit → Find in Files… (`Ctrl+Shift+F`) and Go to File… (`Ctrl+Shift+N`) open one non-modal
  window (`SearchDialog`, modes `SearchView.Mode.TEXT` / `FILES`) driven by `SearchPresenter` over the plain-Java `ProjectSearch`.
  Searches run off the EDT after 250 ms of quiet; a newer query drops older results. Open tabs are searched as typed.
  Skips `intellip.explorer.exclude` names, links/junctions, binary and >4 MB files. File names: prefix, then contains, then
  fuzzy letters in order; `*`/`?` wildcards; a `/` matches the path.
- Replace All asks first, writes closed files to disk (UTF-8, line endings kept) and changes open files through their tab
  (`EditorPresenter.replaceText(Path, String)`, saved). Regex replacements take `$1` groups; plain ones are literal.

## Minecraft log console (bottom tool window)

- Every Minecraft client writes `<game dir>/logs/latest.log` while it runs, whatever the launcher. `ConsolePresenter`
  follows it (`intellip.console.*`; the game dir is `intellip.projects.minecraft-dir`) and drives the passive
  `ConsolePanel` at the bottom of `MainFrame`, like JetBrains' Run window: View → Minecraft Log (Alt+4) or the status bar
  button. It opens by itself when a running game is detected (`reveal-on-session`).
- `PollingLogTailer` **polls** the file (250 ms) and opens it only for each read, so the game can always write, rename and
  compress it. The game replaces the log on every start: a changed first 128 bytes, a shorter file or a deleted file means
  a new session, and the console starts over. The first read takes at most the last 4 MB.
- `GameLogParser` splits `[HH:mm:ss] [thread/LEVEL]: message` lines (mod loader variants too); lines without a header are
  the previous entry's details. The last entry is held until the next header or an idle poll.
- Categories (`LogCategory`): Chat (`[System] [CHAT]` lines: tellraw, say, command feedback), Info, Warnings, Errors,
  Debug, toggled like the launcher's log window, plus a text filter. Stack frames (`\tat …`, `... n more`) are not shown;
  exception messages are. Only the last `max-entries` entries are kept.
- `GameSession` reads the world (`ServerLevel[name]`, `Preparing level "name"`, `Connecting to host`), the integrated
  server version and whether the game stopped (`Stopping!`, `Game crashed!`). Running = log exists, not stopped, written
  within `idle-after`.
- The **/reload** and **F3+T** toolbar buttons reload data packs and resource packs in the running game by typing into its
  window, like the user would (no mod, any launcher). `ConsolePresenter` builds the keystrokes from the game's
  `options.txt` (`GameOptions`: chat key, debug modifier, reload key) and plays them through the `GameKeyboard` port.
  `app/Win32GameKeyboard` (user32 via FFM, Windows only) finds the visible GLFW (`GLFW30`, before 26.x) or SDL
  (`SDL_app`, 26.x) window titled "Minecraft…", brings it to the front (SDL drops keys unless its window is the foreground
  window), posts scancodes, and hands the focus back. Neither the chat nor F3+T works over a screen, and a blind Escape
  would open the pause menu in play, so `Stroke.LeaveScreens` presses Escape until the game holds the mouse (`GetClipCursor`
  smaller than the virtual screen; not "inside the window": a maximized window's borders stick out past the screen), and `Stroke.RestorePause` opens the pause menu again if it had to.
  Enabled only while the game runs in a world. Do not try to embed the game window in a tab: a prototype showed SDL never
  takes the keyboard or mouse as a child window, and an owned overlay window needs global hotkeys to free the mouse.
- Ids in errors, warnings and chat become links when `LogReference.bestMatch` finds them among the project's data pack
  files (the words before an id hint at function or tag). A function error's `on line N` opens the file at that line
  (`EditorView.goToLine`). `MainPresenter` resolves the link through `DataPackIndexer.resolve`, like editor links.

## Syntax highlighting

- Highlighting is **semantic**: it comes from the Brigadier parse of each line, not from regexes over
  keywords. A word is a command only if it parsed as a root literal.
- The analyzer emits `SemanticToken(start, length, TokenKind)`. `TokenKind` is the single vocabulary
  (`COMMAND`, `LITERAL`, `SELECTOR`, `NUMBER`, `COORDINATE`, `RESOURCE_LOCATION`, `STRING`, `NBT_KEY`,
  `BOOLEAN`, `OPERATOR`, `IDENTIFIER`, `TEXT`, `COMMENT`, `MACRO`, `ERROR`, `PLAIN` …).
- An argument type chooses its token kind by implementing `HighlightingArgumentType`. Types with internal
  structure (SNBT, selectors with `[...]`, `block[state]{nbt}`) emit several tokens.
- Text after a parse failure is still lexically highlighted (`FallbackLexer`). Correctness is reported
  by **squiggles** (diagnostics), not by recoloring text red.
- The mapping `TokenKind` → RSyntaxTextArea token type lives in exactly one place
  (`McFunctionTokenMaker`). Colors live in exactly one place (`EditorTheme`) and follow Darcula
  (keyword `#CC7832`, number `#6897BB`, string `#6A8759`, purple `#9876AA`, yellow `#FFC66D`, comment
  `#808080`).

## Autocompletion

- Completion uses Brigadier's own algorithm: parse up to the caret, `findSuggestionContext`, then ask
  every child node of the suggestion parent for suggestions. We reimplement that loop (in
  `McFunctionLanguageSupport`) only so each item knows which node produced it (shown as the item's detail,
  for example `<targets> minecraft:entity`).
- Registry-backed arguments (`minecraft:resource`, `item_stack`, `block_state` …) suggest from
  `registries.json`. Suggestions match with or without the `minecraft:` namespace.
- **Parser values come from the game's code** (`GameArguments` → `GameArgumentInfo` → `ArgumentTypeFactory`): the parser ids
  `ArgumentTypeInfos` registers with their argument class; a registry key passed to that class's constructors
  (`new ResourceOrIdArgument(…, Registries.SLOT_SOURCE, …)`) is its registry; the stream given to
  `SharedSuggestionProvider.suggest` in `listSuggestions` (or the enum of a `StringRepresentableArgument`) is its words: enum
  serialized names, slot names expanded from `SlotRanges`' `(prefix, start, count)` helpers, strings a class registers in its
  static initializer (objective criteria, scoreboard display slots). The lists in `ArgumentTypeFactory` are only defaults
  for the bundled grammar. A parser with no case there but a registry or words from the game becomes a lenient
  `ResourceArgument` (any token, never a false error); one nobody describes stays a `GreedyTokenArgument`.
- `ResourceOrIdArgument` parsers (`loot_table`, `loot_predicate`, `loot_modifier`, `dialog`, `feature`, `*_provider`, the
  registry half of `slot_source`) take an id or the value inline (`{…}`, `[…]`, a quoted string).
- **Block states** come from the data generator's `reports/blocks.json` (`BlockStates`: block → property → values, loaded by
  `MinecraftDataService`, absent in the bundled grammar). `block_state` / `block_predicate` arguments
  (`ResourceArgument.checkStates` / `suggestStates`) complete `name=` then values inside `[ ]` and reject an unknown property or
  value (`TokenSpanException` underlines just that word, "did you mean" via `Typos`). Tags accept any property some block has;
  unknown blocks are not checked. JSON (`JsonLanguageSupport.blockProperties`) does the same, as warnings, for `Name` +
  `Properties`, `block` + `properties` and `blocks` + `state`.
- **SNBT** (`nbt_compound_tag`, `nbt_tag`, `component`, `style`) is parsed by `language/snbt/SnbtDocument`, a tolerant parser that
  keeps offsets and builds a `SnbtNode` tree (1.21.5+ syntax: typed/unsigned/hex numbers, `[B;]`/`[I;]`/`[L;]`, `bool()`,
  `uuid()`, trailing commas, escapes). It stops at the first syntax error, which `SnbtArgument` throws as a `TokenSpanException`
  so only that spot is underlined. `nbt_path` only gets balanced brackets; its keys are checked below.
- **Entity and block entity NBT** comes from the game's code (`GameNbt` → `NbtSchemas`, cached per version as
  `<cache>/<version>/entity-nbt.json`, `NbtSchemaCodec`; bump `FORMAT` when reading changes). Entity classes come from the
  `EntityType` registrations (`register(EntityTypeIds.ZOMBIE, Builder.of(Zombie::new, …))`; a `createNothing` type uses its field's
  generic type, an abstract one its single concrete non-client subclass: `player` → `ServerPlayer`), block entity classes and their
  blocks from `BlockEntityType` registrations. The walk starts at `Entity.load(ValueInput)` / `BlockEntity.loadWithComponents`:
  calls on `this` dispatch on the entity's own class, `super` calls (`Interpreter.Facts.isSpecial`) go up, interface default methods
  are found, any method, constructor or lambda the input is handed to is followed with its parameters bound (a key passed to a
  helper, a key a constructor stored in a field: `Interpreter` keeps `this.x = …` writes in `Facts.fields` and `getfield` as
  `Value.Field`), `child`/`childrenList` open nested compounds. Getters type the key (`getIntOr` → int, strict: another kind is
  ignored by the game); `read(key, codec)` is typed by `GameCodecs` (never strict, codec compounds never complete). An input handed to
  another entity's `load`/`save` marks a compound keyed by its `id` (`Passengers`, `NbtType.Dispatch`). The save side is walked too
  (`NbtPredicate.getEntityTagToCompare`, what `data get` sees, and `saveWithFullMetadata`): keys only saved are write-only
  (`SelectedItem`, block entity `x`/`y`/`z`). A computed key or an input handed to code that cannot be read marks that compound
  incomplete (26.3: every entity and block entity is complete).
- Where NBT goes in commands (`NbtTargets`, from the nodes before the argument, `ArgumentContext`): `summon`'s entity type, `data …
  entity <target>` (`type=` of the selector; `@a`/`@p`/`@r` and names are players; otherwise any entity), `data … block` (any block
  entity), a block's `{…}` in `block_state`/`block_predicate`, a value after a path (`data modify … <path> set value`, the element
  for `append`/`insert`). Storage and macro arguments are not checked. **All NBT problems are warnings** (the game ignores what it
  does not read): an unknown key with a "did you mean" only in a complete compound, a write-only key ("saved but never read"), a
  value of the wrong kind where the read is strict, text components (`CustomName`) like `tellraw`'s. Paths warn about an unknown key
  only where reading and saving are both complete. Completion: keys not written yet (with their type as detail, through the
  suggestion's tooltip), `true`/`false`, `{`, `[`; path keys after `.`. "Any entity" is the union of all entities: completed, never
  warned about.
- **Text components** (`component`, `style`) are also checked against the game's own codec. `GameComponents` reads
  `ComponentSerialization` (the content types put into its id mapper: `text`, `translatable`, `score` …; the `type` key; the
  `extra` field; the `Style.Serializer.MAP_CODEC` fields) through `GameCodecs`, which now tells required fields (`fieldOf`) from
  optional ones (`optionalFieldOf`, `CodecType.Record.optional`), reads `ComponentSerialization.CODEC` as `CodecType.TEXT` and
  flattens a legacy matcher (`createLegacyComponentMatcher(ID_MAPPER, …)`: the `nbt` data sources, `object` sprites) into
  `CodecType.Variants`. `click_event` / `hover_event` take their actions and each action's fields from the enum their codec
  dispatches on (`ClickEvent.Action` constants carry the `MapCodec`). `ComponentChecker` walks the `SnbtNode` tree and follows what
  the game does: an object no content type fits, an unknown `type`, a missing required field, an unknown action or a non-boolean
  `bold` are **errors** (`SnbtArgument` throws them as `TokenSpanException`, the narrowest one); a key nobody reads is only a
  **warning** (the game ignores it; an error instead when no content fits, as it is then the likely cause), with a "did you
  mean". Nested objects whose codec was read incompletely (`player` of an object component, `components` of a shown item) and
  scalar kinds other than booleans are never checked: a false error is worse than a missed one. Empty `ComponentInfo` (bundled
  grammar, unreadable jar) checks nothing.
- **Item components** (`give … diamond[custom_name=…]`, `item_stack`, `item_predicate`): `GameComponents.itemComponents` reads
  `DataComponents`' static init (`register("custom_name", builder -> builder.persistent(ComponentSerialization.CODEC))`) and describes
  each `persistent` codec with `GameCodecs.describeValue`: `ComponentInfo.items` (name → `CodecType`; components with no persistent
  or unreadable codec are left out). `argument/ItemComponents` splits the `[ ]` section (top-level `,`, and `|` in predicates;
  nesting and quotes respected; `!name` removes), completes names from registry `minecraft:data_component_type` (predicates add
  `minecraft:data_component_predicate_type`; no names in the bundled grammar → nothing is completed or checked), warns about an unknown
  `minecraft:`/bare name with a "did you mean" (other namespaces and predicate `count` are never flagged) and runs
  `ComponentChecker.component` on values whose type is text or a list of text (`custom_name`, `item_name`, `lore`). **All item
  component problems are warnings**, even those that are errors in `tellraw`, via `ResourceArgument.warnings` →
  `McFunctionLanguageSupport.LineAnalysis.warnings`. Other component values are not checked.
- **Warnings in commands**: `McFunctionLanguageSupport.LineAnalysis` carries `warnings` next to its single error. An argument type
  that can tell "accepted but suspicious" (`SnbtArgument.warnings`) is asked for them after a successful parse, and `diagnose`
  reports them as `Diagnostic.Severity.WARNING`. A line whose argument fails to parse has only its error.
- Macro functions take their arguments inline (`function ns:macro {id: 1}`, the `arguments` node); `nbt_compound_tag`
  suggests `{` so that form shows next to `with`.
- Auto-popup triggers: letters, space, `@`, `:`, `#`, `~`, `^`, `[`, `,`, `"`. Ctrl+Space always works. Typing `"` or `[`
  also inserts the closing character and moves the caret back between them, which cancels the AutoComplete library's own
  popup, so `EditorPanel.completeAfterPair` opens it once the caret has settled.

### Data pack resources (functions, advancements, loot tables, tags …)

- Data-driven arguments suggest from `DataResources` = a `DataPackLayout` (which folder holds which kind) applied to
  `DataPackContents` (file paths relative to `data/`). Argument types get them via `ParseSource`, used only for completion.
  Parsing and diagnostics never depend on them.
- **The layout comes from the game**: `reports/datapack.json` lists every registry with `elements`/`tags` flags, plus
  `function`/`structure` with their format. Versions without that report use `DataPackLayout.legacy(singular)`, driven by
  the pack format (format < 45 has the seven plural folders). Do not add per-registry folder tables.
- **Vanilla data** is the `data/` folder of the version's game jar (`VanillaDataPack`: names only, nested bundler jar or the
  generator's extracted copy), cached as `<cache>/<version>/vanilla-data.txt`. Feature packs (`data/minecraft/datapacks/`) are skipped.
- **Project data**: `DataPackScanner` lists `data/` of the project folder or of its direct sub folders that are data packs.
  `DataPackIndexer` rescans when a watched folder changes and hands the list to `EditorPresenter.setDataPackFiles`,
  which calls `LanguageSupport.withDataPackFiles`. Folders of another version (`functions/` on 1.21+) are not suggested.
- Argument → kind (`ArgumentTypeFactory`): the `registry` property, else the registry the game's code gives the parser,
  else defaults by parser id (`function`, `loot_table` → `minecraft:loot_table`, `loot_predicate` → `minecraft:predicate`,
  `loot_modifier` → `minecraft:item_modifier`, `dialog`). Old `resource_location` arguments map by node name
  (`advancement`, `recipe`, `template` …).

## Hyperlinks

- Line analysis records every parsed `ResourceArgument` that has a resource kind (`Reference`). `LanguageSupport.linkAt`
  turns the one under the mouse into a `DocumentLink(start, end, target, path)`, where `path` is the target file relative
  to `data/`, built with the active version's `DataPackLayout` (tags → `tags/<kind>/…json`).
- Links exist only for files in the **project's** packs. Vanilla targets live inside the server jar and are not linked.
- `start` must be the start of the resource token: RSyntaxTextArea underlines the token whose offset equals
  `LinkGeneratorResult.getSourceOffset()`.
- A function reference with no file still links (`DocumentLink.exists` false, not for `minecraft:` or tags): Ctrl+click asks to create it
  in the pack of the open file (`MainPresenter.offerToCreate`).
- Tab in a function argument (`LanguageSupport.functionWordAt`, `EditorView.Listener.onTabPressed`): `this` becomes the open function's
  id, `/name` the id of a sibling function, created if missing.
- The view's `LinkGenerator` asks the language port (Ctrl+hover underline, Ctrl+click) and sends the click to
  `Listener.onLinkActivated`. `EditorPresenter` forwards it to `MainPresenter`, which resolves the path in the project's
  packs (`DataPackIndexer.resolve`) and opens the file. The view does not resolve files.

## JSON files (advancements, recipes, loot tables, tags, worldgen …)

- `LanguageSupport.forFile(path)` picks the language for the open file: `.mcfunction` → `McFunctionLanguageSupport`
  (the version's root, also the result for documents without a file), `.json`/`.mcmeta` → `JsonLanguageSupport`, anything
  else → `PlainTextLanguageSupport`. `EditorPresenter` calls it on open, rename, new project files and new grammar.
  The data pack kind comes from the path (`DataPackLayout.dataPath` + `locate`: innermost `data/` followed by a known folder).
- **The schema comes from the game**: the game ships no JSON schema, but it ships thousands of vanilla files of each kind.
  `JsonSchemaBuilder` merges them into a `Shape` tree per kind (keys, value types, strings, array items), split into
  variants by the object's own type key (`type`, `function`, `trigger`, `condition`). Each string position is matched
  against `registries.json` and the vanilla resources of every kind, giving a `Reference` (for example: every recipe
  serializer for a recipe's `type`, items for a loot entry's `name`). Objects keyed by free names (criteria) become maps
  (`Shape.any`). Learned once per version, cached as `<cache>/<version>/vanilla-json-schema.json` (`JsonSchemaCodec`;
  bump `FORMAT` when learning changes). Do not hand-write per-kind JSON schemas.
- Learning copies whole subtrees (components, predicates, keyed maps) into many positions; `ShapeInterner` makes equal
  shapes one shared shape at the end of `build`, and the codec writes each shared shape once (`shared`, `{"@": n}`).
  Shapes are read-only after `build`: never mutate one, it may be shared.
- **Codecs fill in what vanilla never writes** (`GameCodecs` → `CodecType` → `JsonSchemaBuilder.addCodecs` → `CodecAligner`):
  each record codec's fields and what they read (number, boolean, list, map, `Ref` to a registry or kind). Registry
  references are recognized by the key a codec is built from (`ResourceKey.codec(Registries.RECIPE)`, `RegistryFileCodec`,
  holder sets, `BuiltInRegistries.X.byNameCodec()`); functions by `CacheableFunction` (no registry); a bare
  `Identifier.CODEC` field named after a data pack kind (`function`) names that kind. Codecs carry no paths, so each learned
  object is paired with a record: from its parent's field, the kind's root codec (`new RegistryData(Registries.X, CODEC)`
  pairs), or by its keys (all learned keys present, tightest fit, unique). Codecs only add: missing fields (advancement
  `rewards.function`), missing references, and roots for kinds vanilla ships none of. DataFixerUpper combinators
  (`listOf`, `either`, `unboundedMap`, `dispatch`, `xmap` …) are known by name; the game's own helpers are followed into
  their bodies.
- **Dispatching codecs** (objects that name their `type`) take their variants from the game's registrations
  (`Registry.register(registry, "abs", Absolute.MAP_CODEC)`, in a bootstrap method handed to `registerSimple(Registries.X, …)`
  or through a `register(name, codec)` helper): `GameCodecs.Result.variants`, by type registry then type id, become the
  schema's variant tables (`JsonSchema.variant(registry, typeId)`). A position whose codec dispatches is marked
  (`Shape.dispatchKey` / `dispatchRegistry`), so `{"type": "minecraft:add"}` in a float provider is the float provider's
  `add` at any depth, never a density function's. Its type values are strict (the registry in `registries.json` lists every
  type), so a misspelled type warns with a "did you mean". Types registered in loops (density function `Ap2` types) are not
  read; vanilla files still teach them.
- **Every vanilla file must pass**: diagnosing all JSON files of the vanilla data pack gives no warnings (8,266 files for
  26.3). Check this after changing learning, codec reading or diagnostics.
- **Completing a position never depends on vanilla writing it**: `JsonSchemaBuilder.completeComponents` runs after the codecs and
  gives every `components` field (recipe results, item predicates, loot functions nobody uses) all components, and every
  item predicate's `predicates` one entry per component predicate type. Objects keyed by a registry (`Codec.dispatchedMap(registry.byNameCodec(), …)`: entity predicates, component maps) are
  `CodecType.KeyedMap`: one field per entry the game registered a codec for (one level deep, built subtrees are marked visited or
  matching by keys would expand them without end). `LearnedSchemaAuditTest` audits the schema the IDE
  learned from the real game (components objects without keys, registry-keyed positions read as one id; skipped when none is
  cached; the IDE rewrites it on start). When a "registry-defined option is
  not picked up" bug is fixed, fix the rule (every position the codecs know), and add the check to that audit.
- **Data components** come from the data generator's `reports/minecraft/components/item/*.json` (default components of
  every item), merged into every `components` object the vanilla files have. That report only has components some item
  has by default, so `addItemComponentCodecs` (`GameComponents.itemComponents`) and the registry
  `minecraft:data_component_type` add the rest (`custom_name`, `custom_data`, `unbreakable` …), shaped by their codec.
  `components` positions are never collapsed into free-name maps. Positions inside component values (a `can_break` block
  predicate's `components` / `predicates`) get the names only, as a full copy would hold itself again. Defaults and
  component codecs never make a position strict (a custom `item_model` is not an unknown item). Keys in such maps are read like the game: `item_model` and
  `!minecraft:item_model` are `minecraft:item_model`.
- Tags are the exception: their format is fixed and documented, so `JsonLanguageSupport` builds that shape itself, and its ids
  are of the kind the tag's folder names.
- Where a position is unknown and has no dispatch marker, an object's type still finds its keys through
  `JsonSchema.variants` (any kind's variant of that type key). Shapes borrowed that way complete but never warn.
- Highlighting is lexical, like JetBrains JSON (`JsonLexer`: keys `NBT_KEY`, strings, numbers, keywords). Diagnostics: strict JSON
  syntax errors (`JsonDocument`, a tolerant parser that keeps offsets), duplicate keys, and unknown entries where every vanilla
  value is a registry entry (`Reference.strict`), with a "did you mean". Data pack references are never warned about.
- Links: strings whose position names a data pack kind link to the project's file, like command arguments.
- **Resource pack files from the client jar**: `assets/<ns>/<folder>/…json` is a kind of its own, `assets/<folder>`
  (`AssetKinds`; the folders are whatever the client jar has: `models`, `items`, `blockstates`, `atlases`, `equipment`,
  `font`, `particles`, `post_effect` …). Its shape is learned from the vanilla assets like data files
  (`JsonSchemaBuilder.addAsset`), and its strings are matched against the vanilla asset folders too, so a model's textures
  name `assets/textures` and its `parent` `assets/models` (ties broken by the enclosing key). Such references complete
  from the project's resource packs and the client jar, and link to project files (`DataPackContents.file`).
- **Client codecs**: the game keeps client types in id mappers, not registries
  (`ItemModels.ID_MAPPER.put(Identifier.withDefaultNamespace("model"), …)`): their tables are `mapper:<owner>`
  (`mapper:item_models`, `mapper:select_item_model_properties`, `mapper:special_model_renderers` …), complete like a
  registry (`JsonResources.entries`), so unknown types warn. A folder's root codec comes from the code that lists it:
  `FileToIdConverter.json("items")` next to `ClientItem.CODEC.parse(…)`, or both handed to a reload listener
  (`GameCodecs.Result.folders`; also used for data kinds without a root). Block models are read without a codec (Gson):
  vanilla files alone teach them. A schema learned before the client jar existed is learned again.
- **Resource pack assets by name**: where nothing above knows a position, a value whose key's name (or first word) is a
  folder of the project's resource packs, in plural (`item_model` → `items/`, `model` → `models/`, `texture` → `textures/`),
  else the nearest enclosing key that is (`"textures": {"layer0": …}` → `textures/`), suggests and links that folder's
  files; a model's `parent` names a file of the open file's own folder, and `#layer0` references are not links (`DocumentLink.Root.ASSETS`, resolved by `DataPackIndexer.resolveAsset`). Not at
  strict registry positions, and in data pack files only at positions vanilla uses. `DataPackScanner` lists resource packs
  (`pack.mcmeta` + `assets/`) next to data packs; `EditorPresenter.setResourcePackFiles` → `LanguageSupport.withResourcePackFiles`.
- `LanguageSupport.indentsBlocks()` (JSON): Enter after `{`/`[` indents, Enter after `{` closes it; JSON tabs are 2 spaces.

## Language files (translation table)

- For `assets/<ns>/lang/<language>.json` (`LangFile.of`) the editor tab header shows **Raw | Table** (`EditorModeIcons`).
  `TranslationPresenter` drives the passive `TranslationPanel`; `MainFrame` swaps the editor/misode split for the table
  (a card layout), so the mode stays as picked across files, like misode's.
- The table is every `*.json` of the open file's `lang/` folder: rows are keys (the default language's in file order,
  then keys only other languages have), columns are languages, `en_us` (`LangFile.DEFAULT_LANGUAGE`) first and always
  present, then alphabetical. Texts come from open tabs when a file is open (`TranslationPresenter.Documents`), else disk.
- Missing translations (a key a language has no entry for) are tinted, their keys red; the toolbar counts them and filters
  (search, Only missing). Ctrl+click on a missing cell asks to add the `en_us` value (or, if `en_us` misses it, the first
  language that has one), creating the file if needed.
- Edits from the table go through `LangDocument.with`: the smallest text change (existing values replaced in place, new
  keys appended indented like the last one). Open files are edited through their tab and saved right away
  (`EditorPresenter.replaceText(Path, String)`); others are written to disk. Files with JSON errors are shown but not edited.
- Cells show line breaks and backslashes as escapes (`TranslationTable.toCell` / `fromCell`).
- Translation keys in text components link too (`DocumentLink.Root.TRANSLATION`, path = the key): JSON values under a
  `translate` key (`JsonLanguageSupport.linkAt`) and `translate:'…'` / `"translate": "…"` in function lines (found
  lexically, `McFunctionLanguageSupport.translationLinkAt`). Ctrl+click → `TranslationPresenter.translationKeyActivated`: opens
  the resource packs' `en_us.json` that has the key, at its line; else asks for the value (suggested from the key's last
  part) and adds it to `assets/<ns>/lang/en_us.json` of the namespace the key names (`item.brt.minigun` → `brt`), else an
  existing `en_us.json`, else the first non-`minecraft` namespace, creating the file if needed.

## misode (generator site) next to the editor

- For JSON files misode (misode.github.io) has a generator for, the editor tab header shows **Text | Split | misode**, like
  IntelliJ's Markdown editor. `MisodePresenter` drives the passive `MisodePanel`; `MainFrame` lays out the editor split.
- **Which generator comes from misode itself**: its `src/config.json` (fetched by `MisodeCatalog`, cached a day in
  `~/.intellip/misode/config.json`). A generator's folder is its `path`, else its `id`, below `data/<ns>/` (or `assets/<ns>/`
  for `assets` generators); `noPath` and partner (`dependency`) generators are skipped. Do not add a folder table.
  - Data generators named after a registry (`loot_table`, `tag/item`) take their folder from the active version's
    `DataPackLayout` (`LanguageSupport.dataPackLayout()`), so `loot_tables/` and `tags/items/` match before 1.21.
  - Fixed-name files, special-cased like misode does: `pack.mcmeta` (any pack root) → `pack_mcmeta`; an `assets` generator
    without a `path` edits `assets/<ns>/<id><ext>` (`sounds.json`).
- The page is real misode in **JCEF** (`me.friwi:jcefmaven`, Chromium; JavaFX is ruled out). The engine (~150 MB) is
  downloaded on first use only, into `intellip.misode.browser-dir`, by `app/JcefBrowserRuntime` behind the
  `BrowserRuntime` port; its progress shows as a setup card in the misode area and in the status bar. `build()` must run
  off the EDT (JCEF initializes with `invokeAndWait`). Needs `--add-exports=java.desktop/sun.awt=ALL-UNNAMED`.
- Sync: `bridge.js` polls misode's output panel (Ace `#editor` or `textarea.source`) and sends text through
  `window.cefQuery`; text goes in the way a paste does (set the value, fire `blur`, misode imports it). Both sides format
  differently, so `JsonSync.parse` compares by meaning and a text equal to the last synced value is an echo. Only valid
  editor JSON is sent; misode's state at page load is a baseline and never written into the file; misode's edits reach the
  editor as the smallest edit (`EditorView.replaceRange`). Navigating to another generator inside misode stops syncing.
- misode's own output panel is hidden (the editor is the output); its header, credits and ads are left alone.
- **Project mirror** (`misode/PackMirror`): the open folder's packs are copied one-way into a misode project, so misode's
  checker knows the project's own resources and worldgen previews read its density functions. misode keeps project files in
  its IndexedDB (`misode-spyglass-fs`, store `files`, `{uri, type, content}` below `file:///root/projects/intellip-<hash>/`)
  and the project list in localStorage (`misode_projects`, `misode_open_project`). Paths keep the project layout
  (`datapack/data/…`); misode's Spyglass finds packs by `pack.mcmeta`. Text files are copied, others are empty placeholders.
- The mirror is incremental: each entry carries an `intellipStamp` (size:mtime), the page reports the stamps it holds, and
  only differing files are read and sent, in batches of ~1 MB. `bridge.js` holds back `ready` until the last batch is applied.
  misode reads that storage only on start, so added/removed files or a new project reload the page; changed contents do not.
  The mirror runs on each page load and each file switch (the file watcher reports no content edits). The disk wins: files
  created or edited inside misode's project are overwritten or deleted. Never bump the IndexedDB version (misode owns it).

## Blockbench (3D model editor) next to the editor

- For resource pack models (`assets/<ns>/models/**.json`, `ModelTextures.isModel`) the editor tab header shows **Text | Split |
  Blockbench**. Textures get no switch. `BlockbenchPresenter` drives the passive `BlockbenchPanel`; `MainFrame` puts misode and
  Blockbench in one card panel on the right of the editor split (cards, so neither browser ever leaves the window) and lays it out
  for whichever of the two asks for more than Text. misode's own `model` generator is skipped for these files
  (`MisodePresenter.setClaimedFiles`).
- The page is Blockbench's web app (`intellip.blockbench.url`, web.blockbench.net) in the same JCEF engine as misode
  (`BrowserRuntime`). Both panels wrap `ui/browser/BrowserPane`, which owns the browser, the setup/message cards and the focus
  handshake; do not copy that code into a new panel.
- `bridge.js` waits for `Blockbench.setup_successful`, then opens models with Blockbench's own codec: closes every open project,
  `Codecs.java_block.load(model, {path, name})`, then `texture.fromDataURL` for each texture whose `javaTextureLink()` (normalized to
  `ns:path`) the IDE found. The web app has no file system: `ModelTextures.load` reads `assets/<ns>/textures/<path>.png` from the
  model's own pack first, then the project's other resource packs. Vanilla textures (in the client jar) are not loaded into
  Blockbench yet and stay missing there.
- Sync: right after a load the page reports the model compiled by `Codecs.java_block.compile` (`loaded`). It is a baseline and
  never written to the file (Blockbench adds a credit, `format_version`, drops defaults). Later compiles that differ (`changed`,
  polled each second and on `finished_edit`/`undo`/`redo`) reach the editor as the smallest edit. Keys Blockbench adds
  (`credit`, `format_version`, empty objects) are dropped unless the file had them; output is indented with 2 spaces. Editor
  edits reload the model (camera kept) only while the JSON is valid and means something else than either side last showed
  (`JsonSync`).
- Painted textures: each texture's `source` data URL is compared with the one last loaded or sent (not Blockbench's `saved` flag:
  undoing a paint restores the image but not the flag). A change sends the PNG as base64 and `ModelTextures.save` writes it over the
  file it was read from, or into the model's pack for a new location. Locations are validated (no `..`). Textures without a
  resource location (created in Blockbench) are not saved.
- Saving inside Blockbench (Ctrl+S: `export_over`, `save_project`, `save_textures`) saves the IDE's file instead of downloading.

## PNG editor (item pixel art)

- `.png` files open in an editor tab of their own (`PixelArtFiles.isImage`): `EditorTabsView.addImageTab` gives a passive
  `PixelEditorView` (`PixelEditorPanel`), and `EditorPresenter` makes one `PixelEditorPresenter` per image tab. Both tab kinds are
  `TabView`s; tab order, drag, rename, delete, reopen and save-on-leave work as for text. Image tabs have no text: `text()`,
  `text(Path)`, `replaceText` and `goToLine` treat them as if no text were open, so misode, Blockbench and the translation table stay out.
- Inspired by Aseprite, no animation: pencil (B, sizes 1–8, pixel-perfect option), eraser (E), fill (G, contiguous or global),
  eyedropper (I, or Alt with a painting tool), line (L), rectangle select (M), magic wand (W), move (V); Shift adds to a selection,
  Ctrl subtracts, a click deselects; Shift+click with the pencil draws a line from the last point; mirror X/Y. Left button paints the
  primary color, right the secondary (X swaps). Painting tools only change selected pixels while something is selected.
- The model is immutable `Sprite`s (layers bottom first, active layer, palette): edits share untouched layers, so `History` is a
  list of sprites trimmed by pixel count. A gesture in progress is a preview built from the state at the press (strokes re-render
  from it, which keeps translucent strokes even and makes pixel-perfect possible) and becomes one undo step on release. Picking a
  layer is not an edit. Move lifts the selection (or the whole layer) into a floating piece that keeps moving from its own base
  until another edit; paste floats too and switches to Move.
- **One palette per PNG**, saved with its layers in a **sidecar**: `<project>/.intellip/pixelart/<path in project>.json`
  (`~/.intellip/pixelart/<hash>.json` outside a project). Saving writes the visible layers drawn together into the PNG (8-bit RGBA)
  and the layers (base64 PNGs) and palette into the sidecar, with the PNG's SHA-1. If the PNG changed elsewhere, its layers are
  stale and it opens as one layer, but the palette still applies. A first open takes the palette from the image's colors (sorted:
  grays, then 30° hue bands dark to light); a blank image gets a gray ramp. `EditorPresenter.fileMoved` moves sidecars along.
  `.intellip` is in `intellip.explorer.exclude`. An empty `.png` opens as a blank 16×16 image that counts as modified, so it gets written.
- The color panel edits the primary or secondary color (click its swatch): hue ring + saturation/value square, RGB / HSV / HSL
  sliders whose tracks show where each value leads, alpha, hex, and a shade strip (`Colors.shades`: darker leans blue, lighter
  leans yellow, grays stay gray). Double-clicking a palette swatch edits it along (live preview, one undo step on release).
- Layout: tool bar on top; the palette is a narrow column left of the canvas (buttons, then two columns of swatches), outside the
  right-hand column (color panel, layers), so it never scrolls away with it.
- An image with no unsaved edits is read again when its tab shows if its file changed on disk (Blockbench painted it, say).
- `PngCodec` is a port so `pixelart/` stays free of AWT; `app/ImageIoPngCodec` reads any PNG ImageIO reads.

## Testing

- `EntityNbtAuditTest` (skipped without a cached version) reads entity NBT from the real jar and checks vanilla-style commands give
  no warning; add a command there when a false warning is fixed.
- The jar readers (`language/bytecode`) are tested against stand-ins compiled from `src/test/java/net/minecraft/**` and
  `src/test/java/com/mojang/serialization/**`: tiny classes with the same bytecode shape as the game's. Add one when a new
  code pattern is read.
- Every argument type and every `commands.json` quirk gets a unit test in `language/`, run against the
  bundled fallback grammar (no network in tests, ever).
- Presenters are tested with hand-written fake views, a direct `UiExecutor` (`Runnable::run`) and a direct
  `Debouncer`. No Swing in presenter tests.
- UI code is verified by launching the app (`./mvnw spring-boot:run`) and looking at it. On HiDPI screens,
  offscreen renders must apply the screen's default transform, or token spacing looks wrong when it isn't.

## Conventions

- Prefer records for value types (`SemanticToken`, `Diagnostic`, `CompletionItem`, config properties).
- Constructor injection only; no field `@Autowired`.
- Configuration lives under the `intellip.*` prefix in `application.yml`, bound to `IntelliPProperties`.
- Log with SLF4J; never `System.out`.
- Keep Mojang-owned artifacts (server jar, generated reports, game assets) out of the repository.
