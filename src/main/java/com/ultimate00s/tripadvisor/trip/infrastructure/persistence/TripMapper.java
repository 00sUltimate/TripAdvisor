package com.ultimate00s.tripadvisor.trip.infrastructure.persistence;

import com.ultimate00s.tripadvisor.trip.domain.TripRepository;
import org.apache.ibatis.annotations.Mapper;

/** SQL 은 mapper/trip/TripMapper.xml. 도메인 Repository 를 MyBatis 프록시가 직접 구현한다. */
@Mapper
public interface TripMapper extends TripRepository {
}
