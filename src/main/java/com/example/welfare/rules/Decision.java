package com.example.welfare.rules;

import com.example.welfare.allocation.ReasonCode;

public record Decision(boolean allowed, ReasonCode reasonCode) {

    public static final Decision ALLOW = new Decision(true, null);

    public static Decision reject(ReasonCode reasonCode) {
        return new Decision(false, reasonCode);
    }
}
