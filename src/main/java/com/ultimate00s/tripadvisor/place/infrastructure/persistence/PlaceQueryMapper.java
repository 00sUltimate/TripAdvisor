package com.ultimate00s.tripadvisor.place.infrastructure.persistence;

import com.ultimate00s.tripadvisor.place.domain.PlaceQueryRepository;
import com.ultimate00s.tripadvisor.place.domain.PlaceFilter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL 은 mapper/place/PlaceQueryMapper.xml. 배치 쓰기 (PlaceMapper) 와 섞지 않는다. */
@Mapper
public interface PlaceQueryMapper extends PlaceQueryRepository {

    // 인자가 하나뿐이면 MyBatis 가 이름을 붙이지 않아 XML 의 filter.* 를 위해 다시 선언한다.
    @Override
    long count(@Param("filter") PlaceFilter filter);
}
