package com.ultimate00s.tripadvisor.place.application;

import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.common.validation.InputText;
import com.ultimate00s.tripadvisor.place.domain.AreaCode;
import com.ultimate00s.tripadvisor.place.domain.PlaceFilter;
import com.ultimate00s.tripadvisor.place.domain.PlaceQueryRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 관광지 · 지역 조회. page · size 형식은 호출자가 검증해 넘긴다. */
@Service
@Transactional(readOnly = true)
public class PlaceQueryService {

    private static final Set<Integer> CONTENT_TYPES = Set.of(12, 14, 15, 25, 28, 32, 38, 39);
    private static final int KEYWORD_MAX_LENGTH = 50;

    private final PlaceQueryRepository places;

    public PlaceQueryService(PlaceQueryRepository places) {
        this.places = places;
    }

    public PlacePage search(
            int areaCode, Integer sigunguCode, Integer contentTypeId, String keyword, int page, int size) {
        PlaceFilter filter = filter(areaCode, sigunguCode, contentTypeId, keyword);
        List<PlaceItem> items = places.search(filter, size, (long) page * size).stream().map(PlaceItem::from).toList();
        return new PlacePage(items, page, size, places.count(filter));
    }

    public PlaceDetail get(Long placeId) {
        return places.findVisibleById(placeId).map(PlaceDetail::from)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ERR_PLACE_NOT_FOUND, ErrorCode.ERR_PLACE_NOT_FOUND.message()));
    }

    public AreaList areas() {
        // 정렬된 목록이라 시도 (sigunguCode 0) 가 해당 시군구보다 먼저 온다.
        List<AreaList.Area> areas = new ArrayList<>();
        for (AreaCode code : places.findAllAreaCodes()) {
            if (code.sigunguCode() == AreaCode.SIDO) {
                areas.add(new AreaList.Area(code.areaCode(), code.name(), new ArrayList<>()));
            // 배치가 시도 행을 항상 함께 적재하므로 시도 없는 고아 시군구는 무시한다.
            } else if (!areas.isEmpty() && areas.getLast().areaCode() == code.areaCode()) {
                areas.getLast().sigungus().add(new AreaList.Sigungu(code.sigunguCode(), code.name()));
            }
        }
        return new AreaList(areas);
    }

    private PlaceFilter filter(int areaCode, Integer sigunguCode, Integer contentTypeId, String keyword) {
        if (!places.existsArea(areaCode, AreaCode.SIDO)) {
            throw invalidFilter("Unknown areaCode");
        }
        if (sigunguCode != null && (sigunguCode == AreaCode.SIDO || !places.existsArea(areaCode, sigunguCode))) {
            throw invalidFilter("Unknown sigunguCode for areaCode");
        }
        if (contentTypeId != null && !CONTENT_TYPES.contains(contentTypeId)) {
            throw invalidFilter("Unknown contentTypeId");
        }
        String trimmed = keyword.strip();
        if (!InputText.isWellFormed(trimmed) || trimmed.codePointCount(0, trimmed.length()) > KEYWORD_MAX_LENGTH) {
            throw invalidFilter("keyword must be at most 50 characters without NUL or unpaired surrogates");
        }
        // LIKE 메타문자를 글자 그대로 찾도록 이스케이프한다 (기본 ESCAPE 는 \).
        String pattern = trimmed.isEmpty() ? null
                : trimmed.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return new PlaceFilter(areaCode, sigunguCode, contentTypeId, pattern);
    }

    private static BusinessException invalidFilter(String detail) {
        return new BusinessException(ErrorCode.ERR_INVALID_FILTER, detail);
    }
}
