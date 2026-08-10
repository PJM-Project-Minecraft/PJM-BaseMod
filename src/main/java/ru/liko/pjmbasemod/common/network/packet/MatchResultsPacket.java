package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * S→C: итоги раунда для экрана {@code MatchResultsScreen}. Адресный —
 * {@code xpBefore} и {@code xpEarned} персональны получателю.
 *
 * <p>{@code ladder} — лестница званий целиком. {@code RankSyncPacket} несёт лишь текущее
 * и следующее звание, а анимация обязана переваливать через порог со сменой иконки и
 * названия прямо в кадре; десяток записей дешевле любой альтернативы.</p>
 */
public record MatchResultsPacket(
        String winnerTeamId,
        String winnerDisplayName,
        int winnerColor,
        List<TeamResult> teams,
        List<PlayerResult> players,
        int xpBefore,
        int xpEarned,
        List<RankStep> ladder,
        int durationSeconds,
        List<ScenarioOption> candidates
) implements CustomPacketPayload {

    public record TeamResult(String teamId, String displayName, int color,
                             int tickets, int points, boolean eliminated) {}

    /**
     * Кандидат в голосовании за следующий раунд. Едет прямо в итогах, а не отдельным
     * «открыть голосование»: экран и так один, а список известен уже в момент финала.
     * Пустой — каталог сценариев пуст, страницы голосования не будет.
     *
     * @param mode {@code aas} / {@code invasion} — только для бейджа, правил клиент не знает
     */
    public record ScenarioOption(String id, String displayName, String mode) {}

    /**
     * Строка итоговой таблицы; {@code players} приходит отсортированным по счёту убыв.
     * Звание везётся строкой и путём иконки, а не XP: клиент не обязан знать чужой XP,
     * а лестница в пакете нужна только для анимации собственного прогресса.
     */
    public record PlayerResult(UUID uuid, String name, String teamId, int color,
                               int score, int kills, int deaths, int captures,
                               String rankName, String rankIcon) {}

    public record RankStep(int minXp, String displayName, String icon, int accentColor) {}

    public static final Type<MatchResultsPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "match_results"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MatchResultsPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, packet) -> {
                        buf.writeUtf(packet.winnerTeamId());
                        buf.writeUtf(packet.winnerDisplayName());
                        buf.writeVarInt(packet.winnerColor());
                        buf.writeVarInt(packet.teams().size());
                        for (TeamResult team : packet.teams()) {
                            buf.writeUtf(team.teamId());
                            buf.writeUtf(team.displayName());
                            buf.writeVarInt(team.color());
                            buf.writeVarInt(team.tickets());
                            buf.writeVarInt(team.points());
                            buf.writeBoolean(team.eliminated());
                        }
                        buf.writeVarInt(packet.players().size());
                        for (PlayerResult player : packet.players()) {
                            buf.writeUUID(player.uuid());
                            buf.writeUtf(player.name());
                            buf.writeUtf(player.teamId());
                            buf.writeVarInt(player.color());
                            buf.writeInt(player.score());
                            buf.writeVarInt(player.kills());
                            buf.writeVarInt(player.deaths());
                            buf.writeVarInt(player.captures());
                            buf.writeUtf(player.rankName());
                            buf.writeUtf(player.rankIcon());
                        }
                        buf.writeInt(packet.xpBefore());
                        buf.writeInt(packet.xpEarned());
                        buf.writeVarInt(packet.ladder().size());
                        for (RankStep step : packet.ladder()) {
                            buf.writeVarInt(step.minXp());
                            buf.writeUtf(step.displayName());
                            buf.writeUtf(step.icon());
                            buf.writeVarInt(step.accentColor());
                        }
                        buf.writeVarInt(packet.durationSeconds());
                        buf.writeVarInt(packet.candidates().size());
                        for (ScenarioOption option : packet.candidates()) {
                            buf.writeUtf(option.id());
                            buf.writeUtf(option.displayName());
                            buf.writeUtf(option.mode());
                        }
                    },
                    buf -> {
                        String winnerTeamId = buf.readUtf();
                        String winnerDisplayName = buf.readUtf();
                        int winnerColor = buf.readVarInt();

                        int teamCount = buf.readVarInt();
                        List<TeamResult> teams = new ArrayList<>(teamCount);
                        for (int i = 0; i < teamCount; i++) {
                            teams.add(new TeamResult(buf.readUtf(), buf.readUtf(), buf.readVarInt(),
                                    buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
                        }

                        int playerCount = buf.readVarInt();
                        List<PlayerResult> players = new ArrayList<>(playerCount);
                        for (int i = 0; i < playerCount; i++) {
                            players.add(new PlayerResult(buf.readUUID(), buf.readUtf(), buf.readUtf(),
                                    buf.readVarInt(), buf.readInt(), buf.readVarInt(),
                                    buf.readVarInt(), buf.readVarInt(),
                                    buf.readUtf(), buf.readUtf()));
                        }

                        int xpBefore = buf.readInt();
                        int xpEarned = buf.readInt();

                        int stepCount = buf.readVarInt();
                        List<RankStep> ladder = new ArrayList<>(stepCount);
                        for (int i = 0; i < stepCount; i++) {
                            ladder.add(new RankStep(buf.readVarInt(), buf.readUtf(),
                                    buf.readUtf(), buf.readVarInt()));
                        }

                        int durationSeconds = buf.readVarInt();

                        int optionCount = buf.readVarInt();
                        List<ScenarioOption> candidates = new ArrayList<>(optionCount);
                        for (int i = 0; i < optionCount; i++) {
                            candidates.add(new ScenarioOption(buf.readUtf(), buf.readUtf(), buf.readUtf()));
                        }

                        return new MatchResultsPacket(winnerTeamId, winnerDisplayName, winnerColor,
                                List.copyOf(teams), List.copyOf(players), xpBefore, xpEarned,
                                List.copyOf(ladder), durationSeconds, List.copyOf(candidates));
                    }
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
