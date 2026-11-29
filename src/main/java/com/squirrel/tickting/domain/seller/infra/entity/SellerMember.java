package com.squirrel.tickting.domain.seller.infra.entity;

import com.squirrel.tickting.domain.seller.type.SellerMemberStatus;
import com.squirrel.tickting.domain.seller.type.SellerRole;
import com.squirrel.tickting.global.entity.SoftDeletableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;

/** 판매자 계정. 사업체 1개에 대표(OWNER) 1명과 담당자(STAFF) 여러 명이 속한다. */
@Entity
@Table(name = "seller_member")
// 바뀐 컬럼만 저장한다. 전체를 저장하면 본인 정보를 고치는 사이 대표가 비활성화한 상태나 재설정한 비밀번호를 읽을 때 값으로 되돌린다
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
public class SellerMember extends SoftDeletableEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "business_id", nullable = false)
	private SellerBusiness business;

	@Column(nullable = false)
	private String email;

	@Column(nullable = false)
	private String password;

	@Column(nullable = false, length = 50)
	private String name;

	@Column(nullable = false, length = 20)
	private String phone;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private SellerRole role;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private SellerMemberStatus status;

	/** 본인 정보 수정. 사업체의 대표자명(representativeName)은 사업자등록증의 값이라 함께 바꾸지 않는다. */
	public void updateProfile(String name, String phone) {
		this.name = name;
		this.phone = phone;
	}

	public void deactivate() {
		this.status = SellerMemberStatus.INACTIVE;
	}
}
