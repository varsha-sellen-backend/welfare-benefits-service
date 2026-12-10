package com.example.welfare.rollout;

public enum RolloutMode {
    /** Employers inside the percentage are judged by the candidate rule. */
    ROLLOUT,
    /** Everyone is judged by the live rule; for employers inside the percentage the candidate is evaluated and compared. */
    SHADOW
}
