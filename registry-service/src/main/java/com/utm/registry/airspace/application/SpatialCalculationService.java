package com.utm.registry.airspace.application;

import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPointVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.registry.airspace.domain.engine.PolygonSpatialEngine;
import com.utm.registry.airspace.domain.engine.PolylineSampler;
import com.utm.registry.airspace.domain.model.FlattenedPolygon;
import com.utm.registry.airspace.domain.model.FlattenedRing;
import com.utm.registry.airspace.domain.model.GeoCoordinate3D;
import com.utm.registry.airspace.domain.model.ParametricInterval;
import com.utm.registry.airspace.domain.model.SampledPathPoint;
import com.utm.commonlibrary.exception.BadRequestException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class SpatialCalculationService {

    public static final int MAX_SAMPLED_POINTS = PolygonSpatialEngine.MAX_SAMPLED_POINTS;
    private static final PolygonSpatialEngine STATIC_ENGINE = new PolygonSpatialEngine();
    private static final PolylineSampler STATIC_SAMPLER = new PolylineSampler();

    private final PolygonSpatialEngine polygonEngine;
    private final PolylineSampler polylineSampler;

    public SpatialCalculationService(PolygonSpatialEngine polygonEngine, PolylineSampler polylineSampler) {
        this.polygonEngine = polygonEngine;
        this.polylineSampler = polylineSampler;
    }

    public static SpatialCalculationService createDefault() {
        return new SpatialCalculationService(new PolygonSpatialEngine(), new PolylineSampler());
    }

    public void validatePolygon(GeoJsonPolygonVm geometry) {
        if (geometry == null) {
            throw new BadRequestException("Geometry cannot be null");
        }
        polygonEngine.validatePolygon(geometry.type(), geometry.coordinates())
                .ifPresent(msg -> {
                    throw new BadRequestException(msg);
                });
    }

    public double[] computeBoundingBox(GeoJsonPolygonVm geometry) {
        return geometry == null ? null : polygonEngine.computeBoundingBox(geometry.coordinates());
    }

    public static double[] computePolylineBoundingBox(List<AirspaceCheckPointVm> points) {
        if (points == null || points.isEmpty()) {
            return null;
        }
        List<GeoCoordinate3D> coords = points.stream()
                .filter(p -> p != null && p.lat() != null && p.lon() != null)
                .map(p -> new GeoCoordinate3D(p.lat(), p.lon(), p.alt() != null ? p.alt() : 0.0))
                .toList();
        return STATIC_SAMPLER.computePolylineBoundingBox(coords);
    }

    public static boolean isPointInBoundingBox(double lat, double lon, double[] bbox) {
        return STATIC_ENGINE.isPointInBoundingBox(lat, lon, bbox);
    }

    public static boolean doBoundingBoxesIntersect(double[] a, double[] b) {
        return STATIC_ENGINE.doBoundingBoxesIntersect(a, b);
    }

    public boolean isPointInPolygon(double lat, double lon, GeoJsonPolygonVm geometry) {
        return isPointInPolygon(lat, lon, geometry, computeBoundingBox(geometry));
    }

    public boolean isPointInPolygon(double lat, double lon, GeoJsonPolygonVm geometry, double[] bbox) {
        return geometry != null && polygonEngine.isPointInPolygon(lat, lon, geometry.coordinates(), bbox);
    }

    public double calculateDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        return polygonEngine.calculateDistanceMeters(lat1, lon1, lat2, lon2);
    }

    public List<SampledPathPoint> samplePolyline(List<AirspaceCheckPointVm> points, double spacingM) {
        if (points == null || points.isEmpty()) {
            return List.of();
        }
        List<GeoCoordinate3D> coords = points.stream()
                .map(p -> new GeoCoordinate3D(p.lat(), p.lon(), p.alt() != null ? p.alt() : 0.0))
                .toList();
        return polylineSampler.samplePolyline(coords, spacingM);
    }

    public FlattenedPolygon flattenPolygon(GeoJsonPolygonVm geometry) {
        return geometry == null ? null : polygonEngine.flattenPolygon(geometry.coordinates());
    }

    public static boolean isPointInRing(double lat, double lon, FlattenedRing ring) {
        return STATIC_ENGINE.isPointInRing(lat, lon, ring);
    }

    public static boolean isPointInPolygon(double lat, double lon, FlattenedPolygon polygon) {
        return STATIC_ENGINE.isPointInPolygon(lat, lon, polygon);
    }

    public static ParametricInterval solveLinearAltitudeInterval(
            double alt1, double alt2, double lowerBound, double upperBound,
            boolean strictLower, boolean strictUpper) {
        return STATIC_ENGINE.solveLinearAltitudeInterval(alt1, alt2, lowerBound, upperBound, strictLower, strictUpper);
    }

    public static List<ParametricInterval> clipSegmentToPolygon(
            double lat1, double lon1, double lat2, double lon2,
            double tMin, double tMax, FlattenedPolygon polygon) {
        return STATIC_ENGINE.clipSegmentToPolygon(lat1, lon1, lat2, lon2, tMin, tMax, polygon);
    }

    public static List<ParametricInterval> subtractIntervals(
            List<ParametricInterval> base, List<ParametricInterval> remove) {
        return STATIC_ENGINE.subtractIntervals(base, remove);
    }

    public static ParametricInterval solveCircleIntersectionInterval(
            double lat1, double lon1, double lat2, double lon2,
            double centerLat, double centerLon, double radiusM) {
        return STATIC_ENGINE.solveCircleIntersectionInterval(lat1, lon1, lat2, lon2, centerLat, centerLon, radiusM);
    }

    public boolean doesSegmentIntersectPolygon(
            double lat1, double lon1, double lat2, double lon2, GeoJsonPolygonVm geometry) {
        return doesSegmentIntersectPolygon(lat1, lon1, lat2, lon2, geometry, computeBoundingBox(geometry));
    }

    public boolean doesSegmentIntersectPolygon(
            double lat1, double lon1, double lat2, double lon2, GeoJsonPolygonVm geometry, double[] bbox) {
        return geometry != null
                && polygonEngine.doesSegmentIntersectPolygon(lat1, lon1, lat2, lon2, geometry.coordinates(), bbox);
    }
}
