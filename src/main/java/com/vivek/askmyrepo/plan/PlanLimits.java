package com.vivek.askmyrepo.plan;

public record PlanLimits(int asksPerDay, int indexesPerDay) {
    public int forAction(String action) {
        return "index".equals(action) ? indexesPerDay : asksPerDay;
    }
}
