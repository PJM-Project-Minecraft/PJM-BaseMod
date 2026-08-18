package ru.liko.pjmbasemod.client.radio;

import ru.liko.pjmbasemod.common.network.packet.AdminRadioSyncPacket;

import java.util.List;

/** Клиентское зеркало выбора админской радиосети для радиального меню. */
public final class ClientAdminRadioState {

    private static boolean admin;
    private static String selectedTeam = "";
    private static List<AdminRadioSyncPacket.TeamEntry> teams = List.of();

    private ClientAdminRadioState() {}

    public static void update(AdminRadioSyncPacket packet) {
        admin = packet.admin();
        selectedTeam = packet.selectedTeam();
        teams = packet.teams();
    }

    public static void reset() {
        admin = false;
        selectedTeam = "";
        teams = List.of();
    }

    public static boolean admin() { return admin; }
    public static String selectedTeam() { return selectedTeam; }
    public static List<AdminRadioSyncPacket.TeamEntry> teams() { return teams; }
}
