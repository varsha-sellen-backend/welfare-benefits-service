package com.example.welfare.rollout;

public record Rollout(int id, int candidateVersion, int percentage, RolloutMode mode, String salt, boolean active) {

    public boolean includes(java.util.UUID employerId) {
        return Bucketing.included(salt, employerId, percentage);
    }
}
