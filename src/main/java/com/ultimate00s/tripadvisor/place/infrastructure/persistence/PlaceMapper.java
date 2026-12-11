package com.ultimate00s.tripadvisor.place.infrastructure.persistence;

import com.ultimate00s.tripadvisor.place.domain.PlaceRepository;
import org.apache.ibatis.annotations.Mapper;

/** SQL 은 mapper/place/PlaceMapper.xml. 도메인 Repository 를 MyBatis 프록시가 직접 구현한다. */
@Mapper
public interface PlaceMapper extends PlaceRepository {
}
