package hoenncraft.core;

import java.util.Map;

/** One building standing on a map: its model, and where the top left corner of its picture lies. */
final class House {
    int floor;
    final int x, z, wide, deep;
    /** How far the picture of the roof carries on over ground behind the building, in tiles. */
    final int overhang;
    final Building model;
    final Map<Thing.Spot, Piece> pieces;

    House(int floor, int x, int z, int overhang, Building model, Map<Thing.Spot, Piece> pieces) {
        this.floor = floor;
        this.x = x;
        this.z = z;
        this.overhang = overhang;
        this.wide = model.wide;
        this.deep = model.deep;
        this.model = model;
        this.pieces = pieces;
    }
}
