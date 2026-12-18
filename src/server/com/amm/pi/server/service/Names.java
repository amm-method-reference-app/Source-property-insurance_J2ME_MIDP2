package com.amm.pi.server.service;

/** Operation names and shared enumerations used between services. */
public final class Names {
    public static final String[] ROOF = {"SHINGLE", "TILE", "METAL", "WOOD"};
    public static final String[] CONSTRUCTION = {"FRAME", "MASONRY", "BRICK", "STEEL"};
    public static final String[] OCCUPANCY = {"OWNER", "TENANT", "VACANT", "SEASONAL"};
    public static final String[] FLOOD = {"X", "B", "A", "V"};
    public static final String[] YN = {"Y", "N"};
    public static final String[] PAY_METHOD = {"CASH", "CHECK", "CARD", "ACH"};
    public static final String[] ENTITY = {"CUSTOMER", "POLICY", "CLAIM"};

    private Names() {
    }
}
