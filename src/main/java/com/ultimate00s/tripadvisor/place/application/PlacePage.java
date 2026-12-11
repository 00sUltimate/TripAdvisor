package com.ultimate00s.tripadvisor.place.application;

import java.util.List;

public record PlacePage(List<PlaceItem> items, int page, int size, long totalCount) {
}
