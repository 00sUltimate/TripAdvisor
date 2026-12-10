package com.ultimate00s.tripadvisor.review.infrastructure.persistence;

import com.ultimate00s.tripadvisor.review.domain.ReviewRepository;
import org.apache.ibatis.annotations.Mapper;

/** SQL 은 mapper/review/ReviewMapper.xml. 도메인 Repository 를 MyBatis 프록시가 직접 구현한다. */
@Mapper
public interface ReviewMapper extends ReviewRepository {
}
