# VoiceDelete Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fabric-мод: названный голосом блок или существо исчезает из чанка говорящего.

**Architecture:** Плагин Simple Voice Chat отдаёт Opus-пакеты в отдельный поток, где Vosk (ru + en, грамматика из названий) превращает их в id. Игровой поток удаляет сущности сразу, а блоки порциями.

**Tech Stack:** Java 21, Gradle 9.9.4, Fabric Loom 1.20-SNAPSHOT (Mojang mappings), JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-31-voicedelete-design.md`

## Global Constraints
- `minecraft_version=1.21.11`, `loader_version=0.20.1`, `fabric_api_version=0.141.7+1.21.11`
- `de.maxhenkel.voicechat:voicechat-api:2.6.27` (compileOnly, репозиторий `https://maven.maxhenkel.de/repository/public`)
- `com.alphacephei:vosk:0.3.45` (implementation + include; JNA уже есть в Minecraft)
- mod id `voicedelete`, пакет `dev.voicedelete`, без клиентского source set
- Звук 48000 Гц моно; конец фразы 600 мс тишины; не более 4096 блоков за тик
- Все пути проекта ниже относительно `voicedelete/`
- В коммитах без `Co-Authored-By` и упоминаний Claude

## Review Focus
1. Папки моделей нет или она битая: сервер запускается, в лог пишется путь, где ждут модель; мод молчит.
2. `ru_ru.json` не скачался: английские слова работают, русские подхватываются из файла, положенного вручную.
3. Игрок вышел посреди фразы: декодер и распознаватели закрыты, ничего не удаляется.
4. Сказано «вода»: пропадает и вода в затопленных блоках, сами блоки остаются.
5. Слово названо дважды подряд или обеими моделями: одно задание на удаление, не два.

---

### Task 1: Каркас и сопоставление слов

**Files:**
- Create: `settings.gradle`, `build.gradle`, `gradle.properties`, `gradlew*`, `gradle/wrapper/*`, `.gitignore`
- Create: `src/main/resources/fabric.mod.json`
- Create: `src/main/java/dev/voicedelete/Catalog.java`
- Test: `src/test/java/dev/voicedelete/CatalogTest.java`

**Interfaces:**
- Produces: `final class Catalog { void add(String phrase, String id); Set<String> match(String text); Collection<String> phrases(); static String normalize(String s); }`. `normalize`: нижний регистр, `ё`→`е`, всё кроме букв и цифр → один пробел.

- [ ] **Step 1:** Установить JDK 21 (`winget install EclipseAdoptium.Temurin.21.JDK`; сейчас стоит только Java 8). Проверка: `java -version` показывает 21.
- [ ] **Step 2:** `git init`, взять `gradlew*`, `gradle/wrapper`, `settings.gradle`, `build.gradle`, `gradle.properties` из `FabricMC/fabric-example-mod`, ветка `1.21.11`; убрать `splitEnvironmentSourceSets`, `mods`, `publishing`; добавить зависимости из Global Constraints, `testImplementation 'org.junit.jupiter:junit-jupiter:5.11.4'`, `testRuntimeOnly 'org.junit.platform:junit-platform-launcher'`, `test { useJUnitPlatform() }`. В `fabric.mod.json`: `environment: "*"`, entrypoints `main: dev.voicedelete.VoiceDeleteMod`, `voicechat: dev.voicedelete.VoicePlugin`, depends `voicechat`, `fabric-api`.
- [ ] **Step 3:** Тест:

```java
Catalog c = new Catalog();
c.add("Камень", "minecraft:stone");
c.add("Stone", "minecraft:stone");
c.add("Stone Bricks", "minecraft:stone_bricks");
c.add("Взрывун", "minecraft:creeper");
assertEquals(Set.of("minecraft:stone"), c.match("ну камень же"));
assertEquals(Set.of("minecraft:stone_bricks"), c.match("stone bricks"));
assertEquals(Set.of("minecraft:stone"), c.match("stone stone"));
assertEquals(Set.of("minecraft:creeper"), c.match("взрывун"));
assertEquals(Set.of(), c.match("камень2 [unk]"));
assertEquals("черный камень", Catalog.normalize("Чёрный  камень!"));
```

- [ ] **Step 4:** `./gradlew test` → FAIL (нет `Catalog`).
- [ ] **Step 5:** `match` идёт по словам слева направо, берёт самую длинную известную фразу и пропускает её целиком. Одна фраза может давать несколько id.
- [ ] **Step 6:** `./gradlew test` → PASS. Коммит `feat: word catalog`.

### Task 2: Заполнение каталога из переводов

**Files:**
- Create: `src/main/java/dev/voicedelete/Names.java`
- Test: `src/test/java/dev/voicedelete/NamesTest.java`

**Interfaces:**
- Consumes: `Catalog`
- Produces: `static void load(Catalog c, Map<String,String> keyToId, Map<String,String> lang)`; `static Map<String,String> readJson(Path p) throws IOException`; `static Path russian(Path configDir, String mcVersion) throws IOException`. `keyToId`: ключ перевода (`block.minecraft.stone`, `entity.minecraft.cow`) → id.

- [ ] **Step 1:** Тесты: `load` добавляет фразу только для ключей из `keyToId` (лишний ключ `item.minecraft.stick` не матчится; отсутствующий перевод не падает). `russian` при уже существующем `configDir/ru_ru.json` возвращает его без сети.
- [ ] **Step 2:** `./gradlew test` → FAIL.
- [ ] **Step 3:** `russian`: `https://piston-meta.mojang.com/mc/game/version_manifest_v2.json` → JSON версии → `assetIndex.url` → `objects["minecraft/lang/ru_ru.json"].hash` → `https://resources.download.minecraft.net/<первые 2 символа>/<hash>`. `java.net.http.HttpClient`, Gson из Minecraft, запись через временный файл и переименование.
- [ ] **Step 4:** `./gradlew test` → PASS. Коммит `feat: names from game translations`.

### Task 3: Распознавание речи

**Files:**
- Create: `src/main/java/dev/voicedelete/Utterances.java`, `Speech.java`
- Test: `src/test/java/dev/voicedelete/UtterancesTest.java`

**Interfaces:**
- Consumes: `Catalog.match`, `Catalog.phrases`
- Produces: `final class Utterances { Utterances(long silenceMs); void heard(UUID id, long now); List<UUID> finished(long now); void forget(UUID id); }`; `final class Speech implements AutoCloseable { Speech(Path modelsDir, Catalog c, BiConsumer<UUID,Set<String>> onIds); void audio(UUID id, short[] pcm); void forget(UUID id); }`

- [ ] **Step 1:** Тест `Utterances`: `heard(a,0)`, `finished(599)` пуст, `finished(600)` = `[a]`, повторный `finished(700)` пуст; после `heard` + `forget` результат пуст.
- [ ] **Step 2:** `./gradlew test` → FAIL.
- [ ] **Step 3:** `Speech`: один `ScheduledExecutorService`-поток, проверка тишины каждые 100 мс. На игрока два `new Recognizer(model, 48000f, grammar)`, где `grammar` — JSON-массив `c.phrases()` плюс `"[unk]"`. Тексты `getResult`/`getFinalResult` обеих моделей объединяются в один `Set` за фразу, и `onIds` вызывается один раз по её окончании. Нет папки модели → `warn` с полным путём, работает другая модель. Слова вне словаря Vosk отбрасывает сам.
- [ ] **Step 4:** `./gradlew test` → PASS. Коммит `feat: speech recognition`.

### Task 4: Удаление и подключение к игре

**Files:**
- Create: `src/main/java/dev/voicedelete/Eraser.java`, `VoiceDeleteMod.java`, `VoicePlugin.java`, `README.md`

**Interfaces:**
- Consumes: всё из задач 1–3
- Produces: `static void erase(ServerPlayer player, Set<String> ids)`; `static void tick()` (из `ServerTickEvents.END_SERVER_TICK`)

- [ ] **Step 1:** `VoiceDeleteMod`: при `SERVER_STARTED` собрать `keyToId` из `BuiltInRegistries.BLOCK` и `ENTITY_TYPE` (без `minecraft:player` и `air`), загрузить `en_us` из classpath `/assets/minecraft/lang/en_us.json`, `ru_ru` через `Names.russian` в фоне, затем `aliases.json` (`{"взрывун":["minecraft:creeper"]}`), после этого создать `Speech`. При `SERVER_STOPPING` закрыть и очистить очередь.
- [ ] **Step 2:** `VoicePlugin`: на `MicrophonePacketEvent` взять `getSenderConnection()`, декодировать своим `OpusDecoder` на игрока, отдать в `Speech.audio`. Пустые данные пропускать. На `PlayerDisconnectedEvent` закрыть декодер и `Speech.forget`. `onIds` переносить в игровой поток через `server.execute`.
- [ ] **Step 3:** `Eraser`: чанк `player.chunkPosition()` в измерении игрока. Сущности этого чанка с нужным типом, кроме игроков → `discard()`. Блоки от `getMinY()` до `getMaxY()` ставятся в воздух порциями по 4096 с флагами `UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE | UPDATE_SUPPRESS_DROPS | UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS`. Если назван `minecraft:water`, у затопленных блоков `WATERLOGGED=false`.
- [ ] **Step 4:** `./gradlew build` → `BUILD SUCCESSFUL`, jar в `build/libs/`.
- [ ] **Step 5:** `README.md`: какие моды и модели куда класть, e4mc (из дизайна), предупреждение о бэкапе мира.
- [ ] **Step 6:** Проверка в игре на копии мира: Simple Voice Chat `fabric-1.21.11-2.6.28`, `./gradlew runClient`. «камень», «stone», «корова», «вода», «бедрок»; сундук удаляется без дропа; без папки моделей мир открывается.
- [ ] **Step 7:** Проверка с гостем через e4mc + `voice-bridge-for-e4mc`: слово гостя стирает блоки в чанке гостя (нужен второй компьютер, делает пользователь).
- [ ] **Step 8:** Коммит `feat: erase named blocks and entities`.
