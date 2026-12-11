package com.ultimate00s.tripadvisor.place.application;

import java.util.List;

public record AreaList(List<Area> items) {

    public record Area(int areaCode, String name, List<Sigungu> sigungus) {
    }

    public record Sigungu(int sigunguCode, String name) {
    }
}
