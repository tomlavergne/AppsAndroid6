package fr.spotmarine.util

// FICHIER GÉNÉRÉ depuis l'analyse harmonique du marégraphe de Brest (UHSLC h822, 2021-2025)
// et le calage de 16 ports sur les tables SHOM (semaine du 30/11/2026). Ne pas éditer à la main.

internal object TideData {
    /** Niveau moyen de Brest au-dessus du zéro hydrographique (m). */
    const val Z0 = 4.1154

    val CONSTITUENTS = arrayOf(
        C("SA", 0, 0, 1, 0, 0, 0, 0.0, Nodal.none, 0.06352, 248.64),
        C("SSA", 0, 0, 2, 0, 0, 0, 0.0, Nodal.none, 0.03441, 81.85),
        C("Q1", 1, -2, 0, 1, 0, 0, -90.0, Nodal.O1, 0.02204, 102.02),
        C("O1", 1, -1, 0, 0, 0, 0, -90.0, Nodal.O1, 0.06519, 148.33),
        C("P1", 1, 1, -2, 0, 0, 0, -90.0, Nodal.none, 0.02265, 243.86),
        C("K1", 1, 1, 0, 0, 0, 0, 90.0, Nodal.K1, 0.06386, 255.50),
        C("2N2", 2, -2, 0, 2, 0, 0, 0.0, Nodal.M2, 0.05593, 72.13),
        C("MU2", 2, -2, 2, 0, 0, 0, 0.0, Nodal.M2, 0.08824, 103.43),
        C("N2", 2, -1, 0, 1, 0, 0, 0.0, Nodal.M2, 0.41741, 89.11),
        C("NU2", 2, -1, 2, -1, 0, 0, 0.0, Nodal.M2, 0.07768, 85.64),
        C("M2", 2, 0, 0, 0, 0, 0, 0.0, Nodal.M2, 2.04838, 107.27),
        C("L2", 2, 1, 0, -1, 0, 0, 180.0, Nodal.M2, 0.05992, 103.56),
        C("T2", 2, 2, -3, 0, 0, 1, 0.0, Nodal.none, 0.04093, 139.64),
        C("S2", 2, 2, -2, 0, 0, 0, 0.0, Nodal.none, 0.75456, 147.08),
        C("K2", 2, 2, 0, 0, 0, 0, 0.0, Nodal.K2, 0.21459, 144.79),
        C("M3", 3, 0, 0, 0, 0, 0, 0.0, Nodal.M3, 0.01940, 13.09),
        C("MN4", 4, -1, 0, 1, 0, 0, 0.0, Nodal.M2_P2, 0.02167, 57.23),
        C("M4", 4, 0, 0, 0, 0, 0, 0.0, Nodal.M2_P2, 0.05880, 102.66),
        C("MS4", 4, 2, -2, 0, 0, 0, 0.0, Nodal.M2, 0.03615, 176.37),
        C("MK4", 4, 2, 0, 0, 0, 0, 0.0, Nodal.M2K2, 0.01070, 173.98),
        C("S4", 4, 4, -4, 0, 0, 0, 0.0, Nodal.none, 0.00226, 255.64),
        C("2MN6", 6, -1, 0, 1, 0, 0, 0.0, Nodal.M2_P3, 0.02040, 321.96),
        C("M6", 6, 0, 0, 0, 0, 0, 0.0, Nodal.M2_P3, 0.03148, 350.71),
        C("2MS6", 6, 2, -2, 0, 0, 0, 0.0, Nodal.M2_P2, 0.01711, 58.78),
        C("2SM6", 6, 4, -4, 0, 0, 0, 0.0, Nodal.M2, 0.00252, 313.62),
        C("M8", 8, 0, 0, 0, 0, 0, 0.0, Nodal.M2_P4, 0.00234, 230.21),
    )

    val PORTS = arrayOf(
        TidePort("80", "Le Conquet", 48.3667, -4.7833, 1.1, 9.3, -0.074, 0.9994, estuary = false),
        TidePort("82", "Brest", 48.3833, -4.5, 4.5, 4.1, -0.097, 1.0238, estuary = false),
        TidePort("83", "Camaret-sur-Mer", 48.2833, -4.5833, -11.3, -14.7, -0.034, 0.9485, estuary = false),
        TidePort("84", "Morgat", 48.2167, -4.5, -3.0, -6.4, -0.071, 0.9586, estuary = false),
        TidePort("85", "Douarnenez", 48.1, -4.3167, -4.1, -7.9, -0.113, 0.959, estuary = false),
        TidePort("87", "Audierne", 48.0, -4.55, -17.1, -17.4, -0.086, 0.7542, estuary = false),
        TidePort("88", "Penmarc'h / Saint Guénolé", 47.8167, -4.3833, -12.8, -19.6, 0.038, 0.7232, estuary = false),
        TidePort("89", "Le Guilvinec", 47.8, -4.2833, -4.8, -15.7, 0.138, 0.7106, estuary = false),
        TidePort("91", "Loctudy", 47.8333, -4.1667, -8.5, -19.5, -0.032, 0.7109, estuary = false),
        TidePort("93", "Concarneau", 47.8667, -3.9, -5.4, -18.9, 0.013, 0.7248, estuary = false),
        TidePort("95", "Lorient", 47.75, -3.35, -1.1, -18.1, 0.191, 0.732, estuary = false),
        TidePort("97", "Port-Louis (Locmalo)", 47.7, -3.35, 2.4, -15.4, 0.082, 0.7292, estuary = false),
        TidePort("98", "Ile de Groix (Port-Tudy)", 47.65, -3.45, -3.7, -20.5, 0.117, 0.7325, estuary = false),
        TidePort("99", "Etel", 47.65, -3.2, 13.9, 13.9, 0.623, 0.6354, estuary = true),
        TidePort("100", "Quiberon (Port-Maria)", 47.4833, -3.1333, 3.1, -20.9, 0.095, 0.7356, estuary = false),
        TidePort("102", "Quiberon (Port-Haliguen)", 47.4833, -3.1, 13.1, -11.7, -0.17, 0.7712, estuary = false),
    )
}
