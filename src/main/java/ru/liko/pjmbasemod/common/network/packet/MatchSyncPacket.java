package ru.liko.pjmbasemod.common.network.packet;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;

import java.util.ArrayList;
import java.util.List;

/**
 * S→C: снимок матча для HUD. {@code secondsLeft} — остаток текущей фазы, клиент
 * досчитывает его локально от момента получения (как приказ фракции).
 *
 * <p>Пакет адресный: {@code myTeamId} — фракция получателя, по нему HUD решает, чья
 * полоса тикетов «своя», а чья вражеская. Список {@link TeamLine} общий для всех
 * и собирается один раз за тик.</p>
 */
public record MatchSyncPacket(
        boolean active,
        String phase,
        int secondsLeft,
        String myTeamId,
        List<TeamLine> teams,
        /** Имя текущего сценария; пусто — каталог сценариев пуст. */
        String scenarioName,
        /** {@code aas} / {@code invasion}; пусто — сценария нет. */
        String mode,
        /** Роль фракции получателя в Invasion: {@code attacker} / {@code defender}, иначе пусто. */
        String myRole,
        /** Личный счёт получателя за раунд — то, что в конце станет XP. */
        int myScore,
        /** Счёт каждого игрока онлайн для таблицы TAB. */
        List<PlayerScore> playerScores
) implements CustomPacketPayload {

    /**
     * Строка счёта одной фракции.
     *
     * @param startTickets стартовый пул — знаменатель полосы тикетов на HUD
     */
    public record TeamLine(String teamId, String displayName, int color,
                           int tickets, int startTickets, int points, boolean eliminated) {}

    /** Строка счёта игрока онлайн; офлайн-игроки в TAB не отображаются. */
    public record PlayerScore(String playerName, int score) {}

    public static final Type<MatchSyncPacket> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID, "match_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MatchSyncPacket> STREAM_CODEC = StreamCodec.of(
            (buf, packet) -> {
                buf.writeBoolean(packet.active());
                buf.writeUtf(packet.phase());
                buf.writeInt(packet.secondsLeft());
                buf.writeUtf(packet.myTeamId());
                buf.writeVarInt(packet.teams().size());
                for (TeamLine line : packet.teams()) {
                    buf.writeUtf(line.teamId());
                    buf.writeUtf(line.displayName());
                    buf.writeVarInt(line.color());
                    buf.writeVarInt(line.tickets());
                    buf.writeVarInt(line.startTickets());
                    buf.writeVarInt(line.points());
                    buf.writeBoolean(line.eliminated());
                }
                buf.writeUtf(packet.scenarioName());
                buf.writeUtf(packet.mode());
                buf.writeUtf(packet.myRole());
                buf.writeVarInt(packet.myScore());
                buf.writeVarInt(packet.playerScores().size());
                for (PlayerScore score : packet.playerScores()) {
                    buf.writeUtf(score.playerName());
                    buf.writeVarInt(score.score());
                }
            },
            buf -> {
                boolean active = buf.readBoolean();
                String phase = buf.readUtf();
                int secondsLeft = buf.readInt();
                String myTeamId = buf.readUtf();
                int count = buf.readVarInt();
                List<TeamLine> teams = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    teams.add(new TeamLine(buf.readUtf(), buf.readUtf(), buf.readVarInt(),
                            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
                }
                String scenarioName = buf.readUtf();
                String mode = buf.readUtf();
                String myRole = buf.readUtf();
                int myScore = buf.readVarInt();
                int scoreCount = buf.readVarInt();
                List<PlayerScore> playerScores = new ArrayList<>(scoreCount);
                for (int i = 0; i < scoreCount; i++) {
                    playerScores.add(new PlayerScore(buf.readUtf(), buf.readVarInt()));
                }
                return new MatchSyncPacket(active, phase, secondsLeft, myTeamId, List.copyOf(teams),
                        scenarioName, mode, myRole, myScore, List.copyOf(playerScores));
            }
    );

    public static MatchSyncPacket empty() {
        return new MatchSyncPacket(false, "LOBBY", 0, "", List.of(), "", "", "", 0, List.of());
    }

    public boolean isInvasion() {
        return "invasion".equals(mode);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
