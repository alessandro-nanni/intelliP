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
- `reports/blocks.json`: block states and properties (not used yet).

Pipeline (`com.asdrucorp.intellip.minecraft`):

1. Resolve a version via `https://piston-meta.mojang.com/mc/game/version_manifest_v2.json`
   (`latest-release`, `latest-snapshot` or an explicit id).
2. Download that version's `server.jar` from the official URL in its version JSON and verify the sha1.
3. Run `java -DbundlerMainClass=net.minecraft.data.Main -jar server.jar --reports --output <dir>`
   as a **separate process** (we never load Minecraft classes into the IDE's JVM). Check the version
   JSON's `javaVersion.majorVersion` against the runtime first.
4. Cache everything under `~/.intellip/minecraft/<version>/`. Never commit or redistribute
   `server.jar` or the generated reports.
5. Load `commands.json` into a real Brigadier `CommandDispatcher` (`CommandTreeLoader`). Brigadier then
   does the parsing, error positions and suggestion contexts exactly the way the game does.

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
├── project/                  MODEL: ProjectGenerator, PackMcmeta, PackFormats, MinecraftWorlds, PackLinker,
│                             GitInitializer, ProjectService, ProjectFiles, DirectoryWatcher
│                             (plain Java, wired in app/ProjectConfiguration)
├── language/                 MODEL: CommandTreeLoader, McFunctionLanguageSupport, FallbackLexer (no Swing, no Spring)
│   ├── argument/             ArgumentTypeFactory + ArgumentType implementations for minecraft:* parsers
│   └── ...                   SemanticToken, TokenKind, Diagnostic, CompletionItem, LanguageSupport(Provider)
├── presenter/                MainPresenter, EditorPresenter, view interfaces, UiExecutor, Debouncer, Theme
└── ui/                       VIEWS: MainFrame, FlatLafThemes
    ├── editor/               EditorPanel + RSyntaxTextArea adapters (TokenMaker, CompletionProvider,
    │                         DiagnosticsParser, CompletionCellRenderer, EditorTheme)
    └── explorer/             ProjectTreePanel (the sidebar), InlineNameEditor, ExplorerIcons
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
3. **The model knows nothing about UI.** `language/`, `project/` and `minecraft/` never import Swing, AWT, fifesoft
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
  parent of the world's `saves/` folder (works for launcher instances too). `PackLinker` tries a symbolic link,
  then a junction (`mklink /J`) on Windows, and adds the data pack target to `allowed_symlinks.txt`, which
  Minecraft 1.20+ requires for symlinks inside worlds. Link and git failures are warnings, not errors.

## Project tree (explorer sidebar)

- Behaves like VS Code's explorer, driven by `ProjectTreePresenter` through the passive `ProjectTreeView`. File →
  Open Folder… or a new project sets the root. Clicking a file opens it; switching files saves a modified one first
  (JetBrains-style autosave in `EditorPresenter.openFile`).
- New File accepts `a/b/c.mcfunction` (folders are created on the way); a trailing `/` or `\` makes a folder. Names
  are checked against Windows rules on every OS (`ProjectFiles.validateNew`), live while typing.
- Two-way sync: tree actions (create, rename, delete to trash, drag-and-drop move, external drops copy) change the
  disk, and `DirectoryWatcher` pushes outside changes back. Only folders the user expanded are listed and reported.
  On Windows the watcher uses one recursive `FILE_TREE` registration, because a handle per folder would stop Windows
  from renaming or deleting parent folders. Do not switch it to per-folder registration there.
- `ProjectFiles.delete` never follows symbolic links or junctions (pack links into worlds are junctions).
- Hidden names come from `intellip.explorer.exclude`.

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
- Auto-popup triggers: letters, space, `@`, `:`, `#`, `~`, `^`, `[`, `,`. Ctrl+Space always works.

## Hyperlinks (next milestone, design agreed)

- The analyzer will emit `DocumentLink(range, target)` for resource locations that point at datapack
  files: `function`, `#tag` references, loot tables, predicates, advancements …
- Resolution follows the datapack layout `data/<namespace>/<registry dir>/<path>.<ext>`. Since 1.21
  folder names are singular (`function/`, `loot_table/`); older versions use plurals (`functions/`). The
  pack format decides which, so do not hardcode one.
- The view shows links with RSyntaxTextArea's `LinkGenerator` (Ctrl+hover underline, Ctrl+click). The click
  goes to the presenter (`Listener.onLinkActivated`), which opens the target. The view does not resolve files.

## Testing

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
