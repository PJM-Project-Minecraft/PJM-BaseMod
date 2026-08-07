package ru.liko.pjmbasemod.common.match;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.neoforged.fml.loading.FMLPaths;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Каталог сценариев раунда из {@code config/pjmbasemod/scenarios/*.json}. Устроен как
 * {@code VehicleRegistry}: перезагрузка на {@code ServerStartedEvent} и по команде,
 * примеры пишутся при первом запуске.
 *
 * <p>Пустой каталог — рабочее состояние, а не ошибка: матч тогда играет по расстановке точек,
 * снятой при первом старте ({@code MatchSavedData.startingOwners}), ровно как до появления
 * сценариев.</p>
 */
public final class ScenarioRegistry {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final ScenarioRegistry INSTANCE = new ScenarioRegistry();

    private final Map<String, Scenario> scenarios = new LinkedHashMap<>();

    private ScenarioRegistry() {}

    public static ScenarioRegistry get() { return INSTANCE; }

    public static String sanitizeId(String raw) {
        if (raw == null) return "";
        return raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_\\-]", "_");
    }

    private Path directory() {
        return FMLPaths.CONFIGDIR.get().resolve(Pjmbasemod.MODID).resolve("scenarios");
    }

    public synchronized int reload() {
        scenarios.clear();
        Path dir = directory();
        try {
            Files.createDirectories(dir);
            if (isEmptyDir(dir)) writeExample(dir);
        } catch (IOException e) {
            Pjmbasemod.LOGGER.error("Match: не удалось подготовить директорию сценариев {}", dir, e);
            return 0;
        }

        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                    .sorted()
                    .forEach(this::loadFile);
        } catch (IOException e) {
            Pjmbasemod.LOGGER.error("Match: ошибка чтения сценариев из {}", dir, e);
        }

        Pjmbasemod.LOGGER.info("Match: загружено {} сценариев.", scenarios.size());
        warnAboutUncoveredPairs();
        return scenarios.size();
    }

    /**
     * Invasion — всегда дуэль, поэтому при трёх фракциях каждая пара нуждается в своём сценарии,
     * иначе одна и та же сторона систематически остаётся вне ротации. Проверить это может только
     * реестр целиком, поэтому предупреждение здесь, а не в валидации отдельного файла.
     */
    private void warnAboutUncoveredPairs() {
        List<Config.ConfiguredTeam> teams = Teams.all();
        if (teams.size() < 3) return;

        boolean anyInvasion = scenarios.values().stream().anyMatch(s -> s.mode().isInvasion());
        if (!anyInvasion) return;

        List<String> missing = new ArrayList<>();
        for (int i = 0; i < teams.size(); i++) {
            for (int j = i + 1; j < teams.size(); j++) {
                String a = teams.get(i).id();
                String b = teams.get(j).id();
                boolean covered = scenarios.values().stream()
                        .filter(s -> s.mode().isInvasion())
                        .anyMatch(s -> s.plays(a) && s.plays(b));
                if (!covered) missing.add(a + "+" + b);
            }
        }
        if (!missing.isEmpty()) {
            Pjmbasemod.LOGGER.warn("Match: Invasion-сценариев нет для пар {} — эти фракции никогда "
                    + "не встретятся в штурме, а третья будет чаще прочих оставаться вне раунда.",
                    missing);
        }
    }

    private boolean isEmptyDir(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.noneMatch(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"));
        }
    }

    private void loadFile(Path file) {
        String fileName = file.getFileName().toString();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Scenario scenario = GSON.fromJson(reader, Scenario.class);
            if (scenario == null) return;
            scenario.normalize();
            if (scenario.id().isBlank()) {
                scenario.setId(sanitizeId(fileName.substring(0, fileName.length() - ".json".length())));
            }
            if (!dropUnknownTeams(scenario, fileName)) return;
            if (!scenario.isValid()) {
                Pjmbasemod.LOGGER.warn("Match: сценарий {} отбракован — нужно минимум {} стороны, "
                                + "а для режима invasion ровно две с ролями attacker и defender.",
                        fileName, MatchRules.MIN_FACTIONS);
                return;
            }
            scenarios.put(scenario.id(), scenario);
        } catch (Exception e) {
            Pjmbasemod.LOGGER.error("Match: не удалось прочитать сценарий {}", fileName, e);
        }
    }

    /**
     * Стороны, ссылающиеся на несуществующую фракцию, выбрасываются с предупреждением.
     * Проверка возможна прямо на загрузке: список фракций живёт в конфиге, а не в мире.
     *
     * @return {@code false}, если после чистки сторон не осталось вовсе — файл читать дальше незачем
     */
    private boolean dropUnknownTeams(Scenario scenario, String fileName) {
        List<String> unknown = new ArrayList<>();
        for (String team : scenario.sides().keySet()) {
            if (!Teams.isCombatTeam(team)) unknown.add(team);
        }
        if (unknown.isEmpty()) return true;
        Pjmbasemod.LOGGER.warn("Match: в сценарии {} пропущены неизвестные фракции {}", fileName, unknown);
        // sides() отдаёт копию, поэтому чистим через тот же нормализатор: пересобрать карту
        // без чужих ключей проще, чем заводить сеттер ради одного места.
        Map<String, Scenario.Side> kept = new LinkedHashMap<>(scenario.sides());
        unknown.forEach(kept::remove);
        scenario.replaceSides(kept);
        return !kept.isEmpty();
    }

    @Nullable
    public synchronized Scenario get(String id) {
        return scenarios.get(sanitizeId(id));
    }

    public synchronized Collection<Scenario> all() {
        return List.copyOf(scenarios.values());
    }

    public synchronized boolean isEmpty() { return scenarios.isEmpty(); }

    /**
     * Порядок ротации: список {@code match.rotation}, из которого выброшены несуществующие id.
     * Пустой (или полностью невалидный) список означает «все сценарии по алфавиту» — так папку
     * можно наполнять, не трогая конфиг.
     */
    public synchronized List<String> rotation() {
        List<String> configured = new ArrayList<>();
        for (String id : Config.getMatchRotation()) {
            String clean = sanitizeId(id);
            if (scenarios.containsKey(clean)) configured.add(clean);
        }
        return configured.isEmpty() ? List.copyOf(scenarios.keySet()) : configured;
    }

    /**
     * Сценарий по индексу ротации. Индекс берётся по модулю: список меняется правкой конфига
     * и папки, а сохранённый индекс переживает рестарт и легко оказывается за границей.
     */
    @Nullable
    public synchronized Scenario byRotationIndex(int index) {
        List<String> order = rotation();
        if (order.isEmpty()) return null;
        return scenarios.get(order.get(Math.floorMod(index, order.size())));
    }

    /**
     * Пример пишется под первые две боевые фракции конфига — иначе он ссылался бы на чужие id
     * и был бы отбракован собственной же валидацией при первом чтении.
     *
     * <p>{@code points} в примере пуст: id точек задаёт разметка карты, из конфига их не узнать.
     * Пустой список точек означает «расстановку не трогаем», а не «все точки выключены».</p>
     */
    private void writeExample(Path dir) {
        List<Config.ConfiguredTeam> teams = Teams.all();
        if (teams.size() < MatchRules.MIN_FACTIONS) {
            Pjmbasemod.LOGGER.info("Match: пример сценария не создан — в конфиге меньше "
                    + MatchRules.MIN_FACTIONS + " боевых фракций.");
            return;
        }
        String first = teams.get(0).id();
        String second = teams.get(1).id();

        String json = """
                {
                  "id": "example_aas",
                  "displayName": "Пример — AAS",
                  "mode": "aas",
                  "battleMinutes": 0,
                  "sides": {
                    "%s": { "tickets": 300, "startVehicles": [] },
                    "%s": { "tickets": 300, "startVehicles": [] }
                  },
                  "points": {}
                }
                """.formatted(first, second);
        try (Writer writer = Files.newBufferedWriter(dir.resolve("example_aas.json"), StandardCharsets.UTF_8)) {
            writer.write(json);
        } catch (IOException e) {
            Pjmbasemod.LOGGER.error("Match: не удалось создать пример сценария в {}", dir, e);
            return;
        }
        Pjmbasemod.LOGGER.info("Match: создан каталог сценариев с примером в {}", dir);
    }
}
