# Agent Instructions

## Обязательные правила (читать первыми)

1. **Перед началом работы ОБЯЗАТЕЛЬНО прочитай `memory.md`** — там архитектура, конвенции кода, команды сборки и известные грабли проекта.
2. **После важных архитектурных решений и найденных граблей — дополни `memory.md`** (раздел «Решения и договорённости»: дата → решение → причина; грабли — в раздел «Известные грабли»).
3. **Задачи веди в bd (beads), НЕ создавай markdown-списки TODO.** В начале сессии выполни `bd ready` и предложи задачу из списка. Команды: `bd ready`, `bd show <id>`, `bd create`, `bd update <id> --claim`, `bd close <id>`.
4. **Семантический поиск по коду — через Serena** (MCP-сервер, конфиг `.kimi-code/mcp.json`). Для навигации по символам используй инструменты serena (`find_symbol`, `find_referencing_symbols`, `get_symbols_overview`) вместо grep по всему репо. Общая память проекта — `.serena/memories/` (коммитится).
5. **Спеки — источник истины (SDD). Их ревьюим и версионируем.**
   - Любое изменение поведения сначала оформляется в спеке/PRD, ревьюится владельцем и только потом реализуется в коде. Код, расходящийся со спекой, — баг; спека, расходящаяся с решением владельца, обновляется немедленно.
   - **Human-in-the-loop (ADR-007): любая правка спеки/PRD — включая patch-версии и устранение внутренних противоречий — только после явного согласования с пользователем.** Обнаружив расхождение, агент останавливает затронутый участок, предлагает дифф (что/почему/альтернативы/влияние на смежные спеки) и ждёт подтверждения; самостоятельно спеки не правит.
   - **Версионирование**: у каждой спеки в заголовке `Version` + дата + краткая причина изменения (пример: `docs/SPEAKING_TRAINER_SPEC_PART2.md` v1.1). Любая правка спеки = bump версии (patch — уточнения, minor — изменение требований/флоу, major — смена контрактов API) + строка в ченджлоге документа.
   - **Ревью**: перед стартом реализации фазы — кросс-проверка контрактов между спеками (Part 1 ↔ Part 2 ↔ Part 3 ↔ PRD), результат фиксируется в плане фичи (`docs/plan/`), как в разделе «Сверка контрактов спек».
   - **Инструмент**: изменения оформляем через **OpenSpec** (`openspec/`, инициализирован 2026-07-31): новая фича/изменение → `/skill:openspec-propose` (Kimi) или `/opsx:propose` (Claude) → proposal + delta-specs + tasks → реализация → `openspec archive`. Действующие спеки продукта пока живут в `docs/` (PRD, SPEAKING_TRAINER_SPEC_PART1–3) и версионируются вручную; канонические «текущее поведение системы» спеки накапливаются в `openspec/specs/` по мере архивации изменений.
6. **Дисциплинарные скиллы** (`.kimi/skills/`, портированы из obra/superpowers, MIT): **`verification-before-completion`** — не заявляй об успехе/готовности без свежего вывода проверочной команды (реальный exit code, без пайпов!); **`systematic-debugging`** — любой баг/падение сначала через 4-фазный поиск root cause, ≥3 неудачных фикса → стоп и обсуждение архитектуры с пользователем; **`tdd-discipline`** — RED-GREEN для доменной/data/backend-логики (исключения: Compose-UI, прототипы, конфиги).
7. **MTTR-гигиена прогонов (Harness Т6, bd `FunnyEnglish-kyw`)**: перед рискованным прогоном (гейты, массовые правки, незнакомые миграции) — `sh scripts/mttr-snapshot` (~3 с, байт-в-байт снапшот WIP); после неудачи — `sh scripts/mttr-restore` (откат одной командой; HEAD/ветки/stash не трогаются, ignored-файлы сохраняются). Untracked-файлы, появившиеся ПОСЛЕ снапшота, restore удаляет — дерево на время прогона не делить с другой сессией. Обязателен `git config --global core.longpaths true` (грабля №145).

## Дизайн-шоукейс: обязательный флоу при работе с дизайн-системой

Шоукейс (bd `FunnyEnglish-0uo`, 2026-09-07, по образцу tele2-selfcare-android) — dev-only витрина дизайн-системы в `composeApp/src/commonMain/kotlin/com/sotospeak/app/screens/showcase/`. Доступен только в debug/qa-сборках: гейт `AppConfig.debugToolsEnabled`, вход — Профиль → 7 тапов по версии → Debug Menu → «Дизайн-система (шоукейс)» (маршрут `AppScreen.DesignShowcase`, в MainNavHost при выключенном флаге — заглушка).

1. **Добавил/изменил токен или переиспользуемый UI-компонент приложения → синхронизируй шоукейс в той же задаче**: обнови демо соответствующей секции или заведи новую. Шоукейс — витрина дизайн-системы; расхождение с ней = баг.
2. **Новая секция**: (а) элемент в enum `ShowcaseSection` (заголовок — RU); (б) демо-композабл `sections/XSection.kt` на базе `ShowcaseScaffold` + хелперы `ShowcaseDemoKit` (`DemoCard`/`SwatchGrid`, hex без `String.format`); (в) ветка в exhaustive `when` `ShowcaseSectionScreen` (без неё сборка не пройдёт); (г) testTag `showcase_section_<ИмяЭлемента>`.
3. **Ограничения шоукейса**: токены ТОЛЬКО читаем (сгенерированные `SpeakingColorScheme.kt`/`SpeakingTokens.kt`/`tokens.json` руками не править — см. memory.md); без DI/ViewModel — состояние `rememberSaveable` СТРОКАМИ (enum-сейвинг на desktop/wasm ненадёжен); WASM-безопасность (грабли №38/№112); секции с бесконечными анимациями (RecordingKit/Loaders) в UI-тестах не открывать (грабля №49).
4. **Гейты перед закрытием**: `./gradlew :composeApp:desktopTest :composeApp:detekt :composeApp:compileKotlinWasmJs --no-configuration-cache` + живая проверка на эмуляторе со скриншотами индекса/секций в обеих темах (правило владельца о живом тестировании; физ. MIUI-устройство для тапов не годится — блокирует input-инъекции, грабля №96; рецепт — memory.md «Рецепт живого Android-гейта»).

This project uses **bd** (beads) for issue tracking. Run `bd prime` for full workflow context.

> **Architecture in one line:** Issues live in a local Dolt database
> (`.beads/dolt/`); cross-machine sync uses `bd dolt push/pull` (a
> git-compatible protocol), stored under `refs/dolt/data` on your git
> remote — separate from `refs/heads/*` where your code lives.
> `.beads/issues.jsonl` is a passive export, not the wire protocol.
>
> See [SYNC_CONCEPTS.md](https://github.com/gastownhall/beads/blob/main/docs/SYNC_CONCEPTS.md)
> for the one-screen overview and anti-patterns (don't treat JSONL as the
> source of truth; don't `bd import` during normal operation; don't
> reach for third-party Dolt hosting before trying the default).

## Quick Reference

```bash
bd ready              # Find available work
bd show <id>          # View issue details
bd update <id> --claim  # Claim work atomically
bd close <id>         # Complete work
bd dolt push          # Push beads data to remote
```

## Non-Interactive Shell Commands

**ALWAYS use non-interactive flags** with file operations to avoid hanging on confirmation prompts.

Shell commands like `cp`, `mv`, and `rm` may be aliased to include `-i` (interactive) mode on some systems, causing the agent to hang indefinitely waiting for y/n input.

**Use these forms instead:**
```bash
# Force overwrite without prompting
cp -f source dest           # NOT: cp source dest
mv -f source dest           # NOT: mv source dest
rm -f file                  # NOT: rm file

# For recursive operations
rm -rf directory            # NOT: rm -r directory
cp -rf source dest          # NOT: cp -r source dest
```

**Other commands that may prompt:**
- `scp` - use `-o BatchMode=yes` for non-interactive
- `ssh` - use `-o BatchMode=yes` to fail instead of prompting
- `apt-get` - use `-y` flag
- `brew` - use `HOMEBREW_NO_AUTO_UPDATE=1` env var

<!-- BEGIN BEADS INTEGRATION v:1 profile:minimal hash:970c3bf2 -->
## Beads Issue Tracker

This project uses **bd (beads)** for issue tracking. Run `bd prime` to see full workflow context and commands.

### Quick Reference

```bash
bd ready              # Find available work
bd show <id>          # View issue details
bd update <id> --claim  # Claim work
bd close <id>         # Complete work
```

### Rules

- Use `bd` for ALL task tracking — do NOT use TodoWrite, TaskCreate, or markdown TODO lists
- Run `bd prime` for detailed command reference and session close protocol
- Use `bd remember` for persistent knowledge — do NOT use MEMORY.md files

**Architecture in one line:** issues live in a local Dolt DB; sync uses `refs/dolt/data` on your git remote; `.beads/issues.jsonl` is a passive export. See https://github.com/gastownhall/beads/blob/main/docs/SYNC_CONCEPTS.md for details and anti-patterns.

## Agent Context Profiles

The managed Beads block is task-tracking guidance, not permission to override repository, user, or orchestrator instructions.

- **Conservative (default)**: Use `bd` for task tracking. Do not run git commits, git pushes, or Dolt remote sync unless explicitly asked. At handoff, report changed files, validation, and suggested next commands.
- **Minimal**: Keep tool instruction files as pointers to `bd prime`; use the same conservative git policy unless active instructions say otherwise.
- **Team-maintainer**: Only when the repository explicitly opts in, agents may close beads, run quality gates, commit, and push as part of session close. A current "do not commit" or "do not push" instruction still wins.

## Session Completion

This protocol applies when ending a Beads implementation workflow. It is subordinate to explicit user, repository, and orchestrator instructions.

1. **File issues for remaining work** - Create beads for anything that needs follow-up
2. **Run quality gates** (if code changed) - Tests, linters, builds
3. **Update issue status** - Close finished work, update in-progress items
4. **Handle git/sync by active profile**:
   ```bash
   # Conservative/minimal/default: report status and proposed commands; wait for approval.
   git status

   # Team-maintainer opt-in only, unless current instructions forbid it:
   git pull --rebase
   bd dolt push
   git push
   git status
   ```
5. **Hand off** - Summarize changes, validation, issue status, and any blocked sync/commit/push step

**Critical rules:**
- Explicit user or orchestrator instructions override this Beads block.
- Do not commit or push without clear authority from the active profile or the current user request.
- If a required sync or push is blocked, stop and report the exact command and error.
<!-- END BEADS INTEGRATION -->

<!-- BEGIN BEADS CODEX SETUP: generated by bd setup codex -->
## Beads Issue Tracker

Use Beads (`bd`) for durable task tracking in repositories that include it. Use the `beads` skill at `.agents/skills/beads/SKILL.md` (project install) or `~/.agents/skills/beads/SKILL.md` (global install) for Beads workflow guidance, then use the `bd` CLI for issue operations.

### Quick Reference

```bash
bd ready                # Find available work
bd show <id>            # View issue details
bd update <id> --claim  # Claim work
bd close <id>           # Complete work
bd prime                # Refresh Beads context
```

### Rules

- Use `bd` for all task tracking; do not create markdown TODO lists.
- Run `bd prime` when Beads context is missing or stale. Codex 0.129.0+ can load Beads context automatically through native hooks; use `/hooks` to inspect or toggle them.
- Keep persistent project memory in Beads via `bd remember`; do not create ad hoc memory files.

**Architecture in one line:** issues live in a local Dolt DB; sync uses `refs/dolt/data` on your git remote; `.beads/issues.jsonl` is a passive export. See https://github.com/gastownhall/beads/blob/main/docs/SYNC_CONCEPTS.md for details and anti-patterns.
<!-- END BEADS CODEX SETUP -->
