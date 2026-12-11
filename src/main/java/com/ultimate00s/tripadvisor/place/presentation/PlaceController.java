package com.ultimate00s.tripadvisor.place.presentation;

import com.ultimate00s.tripadvisor.place.application.AreaList;
import com.ultimate00s.tripadvisor.place.application.PlaceDetail;
import com.ultimate00s.tripadvisor.place.application.PlacePage;
import com.ultimate00s.tripadvisor.place.application.PlaceQueryService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PlaceController {

    private final PlaceQueryService placeQueryService;

    public PlaceController(PlaceQueryService placeQueryService) {
        this.placeQueryService = placeQueryService;
    }

    @GetMapping("/places")
    public PlacePage search(
            @RequestParam(defaultValue = "11") int areaCode,
            @RequestParam(required = false) Integer sigunguCode,
            @RequestParam(required = false) Integer contentTypeId,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return placeQueryService.search(areaCode, sigunguCode, contentTypeId, keyword, page, size);
    }

    @GetMapping("/places/{placeId}")
    public PlaceDetail get(@PathVariable Long placeId) {
        return placeQueryService.get(placeId);
    }

    @GetMapping("/areas")
    public AreaList areas() {
        return placeQueryService.areas();
    }
}
