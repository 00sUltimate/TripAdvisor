package com.ultimate00s.tripadvisor.member.infrastructure.persistence;

import com.ultimate00s.tripadvisor.member.domain.RefreshTokenRepository;
import org.apache.ibatis.annotations.Mapper;

/** SQL 은 mapper/member/RefreshTokenMapper.xml. */
@Mapper
public interface RefreshTokenMapper extends RefreshTokenRepository {
}
