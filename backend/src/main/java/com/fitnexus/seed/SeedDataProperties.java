package com.fitnexus.seed;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "fitnexus.seed")
public class SeedDataProperties {

    private boolean enabled = false;
    private int locationCount = 12;
    private int memberCount = 1500;
    private int monthsOfHistory = 6;
    private long randomSeed = 20260401L;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getLocationCount() {
        return locationCount;
    }

    public void setLocationCount(int locationCount) {
        this.locationCount = locationCount;
    }

    public int getMemberCount() {
        return memberCount;
    }

    public void setMemberCount(int memberCount) {
        this.memberCount = memberCount;
    }

    public int getMonthsOfHistory() {
        return monthsOfHistory;
    }

    public void setMonthsOfHistory(int monthsOfHistory) {
        this.monthsOfHistory = monthsOfHistory;
    }

    public long getRandomSeed() {
        return randomSeed;
    }

    public void setRandomSeed(long randomSeed) {
        this.randomSeed = randomSeed;
    }
}
