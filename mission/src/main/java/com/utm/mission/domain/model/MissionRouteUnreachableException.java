package com.utm.mission.domain.model;

public class MissionRouteUnreachableException extends RuntimeException {

    private final String segmentDetail;

    public MissionRouteUnreachableException(String segmentDetail) {
        super(segmentDetail);
        this.segmentDetail = segmentDetail;
    }

    public String getSegmentDetail() {
        return segmentDetail;
    }
}
