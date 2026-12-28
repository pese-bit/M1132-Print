package org.m1132print;

enum PrintJobState {
    CREATED, VALIDATING, PREPARING, CONNECTING, SENDING, AWAITING_DEVICE, DONE;
    boolean isTerminal() { return this == DONE; }
}
