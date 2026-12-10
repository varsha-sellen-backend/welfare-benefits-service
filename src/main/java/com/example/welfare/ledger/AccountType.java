package com.example.welfare.ledger;

/**
 * Kinds of ledger account.
 *
 * <p>A closed ledger where no account may go negative and every account sums to zero can only hold zeros,
 * so money needs a place to enter from. {@link #EMPLOYER_CONTRIBUTION} is that place: it records what an
 * employer has paid into the platform and is the only type allowed to run negative.
 */
public enum AccountType {
    EMPLOYER_CONTRIBUTION(true),
    EMPLOYER_FUNDING(false),
    EMPLOYEE_WALLET(false),
    /** Money reserved by an authorization until it is captured or voided. */
    EMPLOYEE_HOLD(false),
    MERCHANT_SETTLEMENT(false);

    private final boolean mayGoNegative;

    AccountType(boolean mayGoNegative) {
        this.mayGoNegative = mayGoNegative;
    }

    public boolean mayGoNegative() {
        return mayGoNegative;
    }
}
