# Next steps: closing the gap with Spyglass

Model tags follow `todo.md`: `Haiku` for trivial edits, `Sonnet` for bounded features inside the existing MVP structure,
`Opus` for new subsystems that need real design. Every step keeps the rule that language data comes from Mojang
(reports, the server jar, the client jar), never from hand-written tables.

## 1. Block states `Sonnet`

`[facing=north]` after a block id (`setblock`, `fill`, `block_predicate`, `execute if block`, JSON `Properties`) is
neither completed nor validated.

- Source: the data generator's `reports/blocks.json`, already generated per version: every block, its properties, their
  allowed values and the default state.
- Load it next to `registries.json` in `MinecraftDataService` and give it to `ResourceArgument` (block arguments) and
  to JSON support (keys under `Properties` / `state` of a block position).
- Complete property names, then values. Warn about an unknown property or value, with a "did you mean". Tags
  (`#minecraft:logs[...]`) accept any property the tag's blocks share.
- Done when completion and squiggles work in commands and JSON, and unit tests run against a small `blocks.json`
  fixture.

## 2. SNBT parser `Sonnet`

`{…}` in commands only has its brackets and quotes balanced (`SnbtArgument`, `Readers.readBalancedToken`).

- Source: none, because SNBT is a grammar. Write a tolerant parser that keeps offsets, like `JsonDocument`. Follow the
  1.21.5+ syntax: unquoted strings, typed numbers (`1b`, `2s`, `3L`, `1.5f`, `1d`, also unsigned and hex forms), typed
  arrays (`[B;…]`, `[I;…]`, `[L;…]`), `true`/`false`, `bool(…)`, `uuid(…)`, heterogeneous lists.
- Report real syntax errors (`{a:}`, `[I;1,b]`, bad escapes, unclosed strings) at their position. Keep highlighting
  lexical (`StructureLexer`).
- Done when every `nbt_compound_tag`, `nbt_tag`, `component` and `style` argument and inline value is parsed.
  Validating the content is steps 3 and 4.

## 3. Text components in commands `Sonnet`

`tellraw @a {"tesdaxt": adsa}` gives no warning. The game rejects it because there is no content key and the field
is unknown.

- Depends on step 2 (SNBT tree).
- Source: the text component codecs (`ComponentSerialization`), already read by `GameCodecs`.
- Expose the learned JSON schema to command arguments: `component` / `style` arguments, and text inside item
  components (`custom_name`, `lore`), are checked like a JSON position. That gives unknown keys with a "did you
  mean", missing content (`text`, `translate`, `score`, `selector`, `keybind`, `nbt`, `object`), `color`, and
  `click_event` / `hover_event` actions.
- The same mechanism checks item components in `give` / `item_stack` / `item_predicate`
  (`diamond[custom_name=…]`) against the data component codecs and the components report.
- Done when the example above warns, and valid vanilla-style components from `tellraw` docs give nothing.
- Item components (`diamond[custom_name=…]`): done, see CLAUDE.md (names, did-you-mean, text values as warnings).

## 4. Entity and block entity NBT `Opus`

`summon zombie ~ ~ ~ {NoAI:1b}`, `data merge entity`, `data get … <path>` and NBT paths know nothing about the keys
an entity or block entity has.

- Depends on step 2.
- Source: the game's code. There is no report and no codec for the whole object. Entities read NBT in
  `readAdditionalSaveData(ValueInput)` (`input.getBooleanOr("NoAI", …)`, `input.read("Brain", codec)`), block
  entities in `loadAdditional`.
- New reader in `language/bytecode`: find each entity's class from its `EntityType` registration
  (`register("zombie", EntityType.Builder.of(Zombie::new, …))`), walk the read methods up the class hierarchy and into
  helpers, and collect every key with its type (from the `getXxx` method name, or from the codec passed to `read`).
  Same for block entities through `BlockEntityType`.
- Best effort: keys computed at runtime can be missed, so unknown keys are warnings only where the class was read
  completely, and never errors.
- Completion of keys in SNBT and in NBT paths (`Inventory[0].components`), types of values.
- Done when entity and block entity schemas are cached per version, fixtures cover the patterns, and summoning
  vanilla-style entities gives no false warnings.
- Done, see CLAUDE.md (Entity and block entity NBT). Not covered yet: the `nbt=` selector option, item `entity_data` /
  `block_entity_data` components, `data … storage` contents (step 6), registry id completion of values.

## 5. Precision: ranges, enum values, docs, version history `Opus`

Codecs give field names and kinds, not ranges or documentation.

- Ranges and enums are in the code too: `Codec.intRange(0, 255)`, `ExtraCodecs.POSITIVE_INT`, `NON_NEGATIVE_FLOAT`,
  `StringRepresentable.fromEnum(Type::values)` (enum serialized names, which `GameCode.enumNames` already reads).
  Extend `CodecType.Plain` with min/max and allowed values, keep them through `CodecAligner` and `JsonSchemaCodec`, and
  warn when a value is out of range or not allowed.
- Version history: compare the schemas of two cached versions to mark fields as added or removed ("since 26.3"),
  shown in completion details. No hand-written `since` tables.
- Docs: Mojang ships none. Show what is known instead (kind, range, allowed values, referenced registry) as hover or
  completion detail. Do not copy community documentation.
- Done when ranges and enums warn in JSON and SNBT, and completion shows ranges and since-versions.
- Done, see CLAUDE.md (Ranges and enum names, Version history). Not covered yet: ranges of entity NBT keys read with
  getters (`getIntOr`) and of text component fields, hover (the editor has no hover port; details show in completion).

## 6. Tracking across files `Opus`

Only file references are tracked today. Spyglass also tracks scoreboard objectives, tags, storages and macro
parameters.

- Source: the project itself. Build a project symbol index of definitions and uses: `scoreboard objectives add`,
  `tag @s add`, `data modify storage`, `$(name)` in macro functions, function calls with inline arguments.
- Needs file contents. `DataPackIndexer` reads names only today; add a content index that is refreshed on save and
  from open tabs, kept off the EDT.
- Uses: complete objectives, tags, storages and storage paths; complete macro parameter names inside
  `function ns:macro {…}` (this replaces the "Suggest macro parameter names" task); warn about an objective used but
  never created (as a weak warning); go to definition; find usages.
- Done when completion and Ctrl+click work for all four, with presenter tests using fake views.
- Done, see CLAUDE.md (Tracking across files). Not covered yet: symbols inside macro lines other than `$(name)`
  (macro lines are not parsed), `function … with storage` paths as macro arguments, warnings for tags or storages read
  but never written, rename. Checked on a real pack (Burgeon, 281 functions): indexed in ~0.1 s, no weak warnings.

## 7. Edge cases and regression safety `Sonnet`

The heuristics (codec reading, key matching, slot and enum extraction) have only been checked with the vanilla
zero-warning check, on 26.3 only.

- Turn the zero-warning check into a test that runs when a cached version is present, skipped otherwise (tests stay
  offline). It covers every vanilla data file and every client-jar asset.
- Run it against `26.4-pre-2` and every newer snapshot as it comes out. Fix what breaks in the readers, not with
  special cases.
- Add a corpus of real community data packs and resource packs (licensed for it) as a second check: no false errors
  allowed.
- Log what each reader could not read (unknown parser patterns, unresolved codecs) so gaps show up per version.
- Done when the check runs for 26.3 and 26.4-pre-2 with zero warnings, and the logs list unread patterns.
