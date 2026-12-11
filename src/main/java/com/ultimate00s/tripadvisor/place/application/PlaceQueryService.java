package com.ultimate00s.tripadvisor.place.application;

import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.common.validation.InputText;
import com.ultimate00s.tripadvisor.place.domain.AreaCode;
import com.ultimate00s.tripadvisor.place.domain.PlaceFilter;
import com.ultimate00s.tripadvisor.place.domain.PlaceQueryRepository;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 관광지 · 지역 조회. page · size 형식은 호출자가 검증해 넘긴다. */
@Service
@Transactional(readOnly = true)
public class PlaceQueryService {

    /** 목록 캐시 이름. Redis 키 접두사를 겸해 실제 키는 {@code places:list:<질의 해시>} 다. */
    public static final String LIST_CACHE = "places:list";

    private static final Set<Integer> CONTENT_TYPES = Set.of(12, 14, 15, 25, 28, 32, 38, 39);
    private static final int KEYWORD_MAX_LENGTH = 50;

    private final PlaceQueryRepository places;

    public PlaceQueryService(PlaceQueryRepository places) {
        this.places = places;
    }

    // 검증 실패는 예외라 캐시되지 않는다. 무효화는 하지 않는다 (명세 F02 가 TTL 만큼의 반영 지연을 허용).
    @Cacheable(cacheNames = LIST_CACHE,
            key = "T(com.ultimate00s.tripadvisor.place.application.PlaceQueryService)"
                    + ".listCacheKey(#areaCode, #sigunguCode, #contentTypeId, #keyword, #page, #size)")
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

    /** 목록 캐시 키: 정규화한 질의의 SHA-256 hex. keyword 는 strip 한 값이라 앞뒤 공백만 다른 질의는 같은 키다. */
    public static String listCacheKey(
            int areaCode, Integer sigunguCode, Integer contentTypeId, String keyword, int page, int size) {
        // 자유 문자열 keyword 를 맨 끝에 둬 구분자 충돌이 없다. null 은 "null" 로 남아 0 등과 구분된다.
        String query = areaCode + "|" + sigunguCode + "|" + contentTypeId + "|" + page + "|" + size + "|"
                + keyword.strip();
        // UTF-8 인코딩은 짝 없는 surrogate 를 '?' 로 바꿔 400 대상 keyword 가 정상 keyword 의 캐시를 맞힐 수 있어
        // UTF-16 code unit 을 그대로 해시한다.
        ByteBuffer units = ByteBuffer.allocate(query.length() * Character.BYTES);
        units.asCharBuffer().put(query);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(units.array()));
        } catch (NoSuchAlgorithmException e) {
            // 모든 Java 플랫폼은 SHA-256 을 제공해야 한다 (MessageDigest 명세).
            throw new IllegalStateException(e);
        }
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
