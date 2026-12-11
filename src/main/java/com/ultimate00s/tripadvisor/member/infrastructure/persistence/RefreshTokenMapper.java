package com.ultimate00s.tripadvisor.member.infrastructure.persistence;

import com.ultimate00s.tripadvisor.member.domain.RefreshTokenRepository;
import java.time.OffsetDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SQL 은 mapper/member/RefreshTokenMapper.xml. */
@Mapper
public interface RefreshTokenMapper extends RefreshTokenRepository {

    // 인자가 둘이라 XML 의 이름을 고정하려고 다시 선언한다.
    @Override
    int deleteExpired(@Param("now") OffsetDateTime now, @Param("limit") int limit);
}
