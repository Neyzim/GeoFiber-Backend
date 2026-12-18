package com.geofiber.geofiber_backend.services.geo;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.linearref.LinearLocation;
import org.locationtech.jts.linearref.LocationIndexedLine;

import java.util.Optional;

/**
 * Pedaço do traçado de um cabo entre dois lugares (onde o sinal entra na fibra e onde sai). Cada
 * lugar é levado ao ponto mais próximo do traçado; o pedaço sai na ordem da caminhada e com o
 * comprimento geodésico em metros.
 */
public final class CableSegments {
    private static final double EARTH_RADIUS_METERS = 6_371_008.8;

    private CableSegments() {
    }

    public record Segment(LineString path, long lengthMeters) {
    }

    public static Optional<Segment> between(LineString line, Point from, Point to) {
        if (line == null || from == null || to == null || line.isEmpty()) {
            return Optional.empty();
        }
        LocationIndexedLine indexed = new LocationIndexedLine(line);
        LinearLocation start = indexed.project(from.getCoordinate());
        LinearLocation end = indexed.project(to.getCoordinate());
        int order = start.compareTo(end);
        if (order == 0) {
            return Optional.empty();
        }
        Geometry piece = order < 0 ? indexed.extractLine(start, end) : indexed.extractLine(end, start).reverse();
        if (!(piece instanceof LineString path) || path.getNumPoints() < 2) {
            return Optional.empty();
        }
        path.setSRID(line.getSRID());
        return Optional.of(new Segment(path, Math.round(lengthMeters(path))));
    }

    private static double lengthMeters(LineString path) {
        Coordinate[] points = path.getCoordinates();
        double total = 0;
        for (int i = 1; i < points.length; i++) {
            total += haversine(points[i - 1], points[i]);
        }
        return total;
    }

    private static double haversine(Coordinate a, Coordinate b) {
        double lat1 = Math.toRadians(a.y);
        double lat2 = Math.toRadians(b.y);
        double dLat = lat2 - lat1;
        double dLon = Math.toRadians(b.x - a.x);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(h));
    }
}
