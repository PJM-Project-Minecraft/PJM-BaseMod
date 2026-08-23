package ru.liko.pjmbasemod.common.hud;

/** Reuses the immutable HUD readout until the rounded health values actually change. */
public final class HealthBarTextCache {
    private int health = Integer.MIN_VALUE;
    private int maxHealth = Integer.MIN_VALUE;
    private String readoutText = "";

    public void update(int health, int maxHealth) {
        if (this.health == health && this.maxHealth == maxHealth) return;
        this.health = health;
        this.maxHealth = maxHealth;
        readoutText = health + " / " + maxHealth + " HP";
    }

    public String readoutText() {
        return readoutText;
    }
}
