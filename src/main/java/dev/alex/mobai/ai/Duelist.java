package dev.alex.mobai.ai;

/** Common contract for automated bout participants. */
public interface Duelist {
    CombatInventory inventory();

    int bout();

    void setBout(int bout);

    String fighterId();
}
