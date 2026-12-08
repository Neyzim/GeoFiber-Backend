package com.geofiber.geofiber_backend.services.geo;

import com.geofiber.geofiber_backend.dto.geo.CoordinateDto;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CableSegmentsTest {
    private static final CoordinateDto FIRST = new CoordinateDto(-46.63, -23.55);
    private static final CoordinateDto SECOND = new CoordinateDto(-46.62, -23.54);
    private static final CoordinateDto THIRD = new CoordinateDto(-46.61, -23.53);
    private static final LineString LINE = GeometryMapper.toLineString(List.of(FIRST, SECOND, THIRD));

    @Test
    void cutsBetweenTheNearestPointsOfTheLine() {
        var segment = CableSegments.between(LINE, point(FIRST), point(SECOND)).orElseThrow();

        assertEquals(List.of(FIRST, SECOND), GeometryMapper.fromLineString(segment.path()));
        assertEquals(4326, segment.path().getSRID());
        assertTrue(segment.lengthMeters() >= 1500 && segment.lengthMeters() <= 1600, "length " + segment.lengthMeters());
    }

    @Test
    void keepsWalkingOrderWhenSignalGoesBackwards() {
        var forward = CableSegments.between(LINE, point(FIRST), point(THIRD)).orElseThrow();
        var backward = CableSegments.between(LINE, point(THIRD), point(FIRST)).orElseThrow();

        assertEquals(List.of(THIRD, SECOND, FIRST), GeometryMapper.fromLineString(backward.path()));
        assertTrue(Math.abs(forward.lengthMeters() - backward.lengthMeters()) <= 1);
    }

    @Test
    void projectsPointsOutsideTheLine() {
        // ~50 m a sudeste do primeiro vértice, fora do traçado.
        var beside = point(new CoordinateDto(-46.6297, -23.5503));

        var segment = CableSegments.between(LINE, beside, point(SECOND)).orElseThrow();

        CoordinateDto start = GeometryMapper.fromLineString(segment.path()).get(0);
        assertEquals(-46.63, start.longitude(), 0.0005);
        assertEquals(-23.55, start.latitude(), 0.0005);
    }

    @Test
    void emptyWhenBothPointsProjectToTheSamePlace() {
        assertTrue(CableSegments.between(LINE, point(SECOND), point(SECOND)).isEmpty());
    }

    @Test
    void emptyWhenLineOrPointIsNull() {
        assertTrue(CableSegments.between(null, point(FIRST), point(SECOND)).isEmpty());
        assertTrue(CableSegments.between(LINE, null, point(SECOND)).isEmpty());
        assertTrue(CableSegments.between(LINE, point(FIRST), null).isEmpty());
    }

    private static Point point(CoordinateDto coordinate) {
        return GeometryMapper.toPoint(coordinate);
    }
}
