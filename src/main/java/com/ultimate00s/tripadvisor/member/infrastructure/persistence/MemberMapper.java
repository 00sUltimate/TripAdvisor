package com.ultimate00s.tripadvisor.member.infrastructure.persistence;

import com.ultimate00s.tripadvisor.member.domain.MemberRepository;
import org.apache.ibatis.annotations.Mapper;

/** SQL 은 mapper/member/MemberMapper.xml. 도메인 Repository 를 MyBatis 프록시가 직접 구현한다. */
@Mapper
public interface MemberMapper extends MemberRepository {
}
