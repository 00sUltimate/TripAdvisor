package com.ultimate00s.tripadvisor.place.infrastructure.persistence;

import com.ultimate00s.tripadvisor.place.domain.PlaceQueryRepository;
import org.apache.ibatis.annotations.Mapper;

/** SQL 은 mapper/place/PlaceQueryMapper.xml. 배치 쓰기 (PlaceMapper) 와 섞지 않는다. */
@Mapper
public interface PlaceQueryMapper extends PlaceQueryRepository {
}
