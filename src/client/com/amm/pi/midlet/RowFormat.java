package com.amm.pi.midlet;

/** Turns one result row into a line of text. */
interface RowFormat {
    String format(String[] row);
}
