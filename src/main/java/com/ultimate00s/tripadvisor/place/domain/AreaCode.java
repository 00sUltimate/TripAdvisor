package com.ultimate00s.tripadvisor.place.domain;

/** 법정동 지역 코드. sigunguCode 0 은 시도 자체다. */
public record AreaCode(int areaCode, int sigunguCode, String name) {

    public static final int SIDO = 0;
}
