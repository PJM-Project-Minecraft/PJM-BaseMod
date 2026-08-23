package ru.liko.pjmbasemod.common.hud;

/** Reuses immutable HUD strings until the rounded health values actually change. */
public final class HealthBarTextCache {
    private int health = Integer.MIN_VALUE;
    private int maxHealth = Integer.MIN_VALUE;
    private String healthText = "";
    private String maxHealthText = "";

    public void update(int health, int maxHealth) {
        if (this.health != health) {
            this.health = health;
            healthText = Integer.toString(health);
        }
        if (this.maxHealth != maxHealth) {
            this.maxHealth = maxHealth;
            maxHealthText = "/" + maxHealth;
        }
    }

    public String healthText() {
        return healthText;
    }

    public String maxHealthText() {
        return maxHealthText;
    }
}
