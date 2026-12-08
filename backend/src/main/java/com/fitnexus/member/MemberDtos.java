package com.fitnexus.member;

import com.fitnexus.common.time.IndiaTimeUtils;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public final class MemberDtos {

    private MemberDtos() {}

    public record RegisterMemberRequest(
            @NotNull Long homeLocationId,
            @NotBlank @Size(max = 30) String memberCode,
            @NotBlank @Size(max = 150) String fullName,
            @NotBlank @Email @Size(max = 150) String email,
            @NotBlank @Pattern(regexp = "^(\\+91)?[6-9][0-9]{9}$", message = "Must be a valid Indian mobile number") String phone,
            @Size(max = 20) String gender,
            @Past LocalDate dateOfBirth,
            LocalDate joinedDate
    ) {}

    public record UpdateMemberRequest(
            @NotNull Long homeLocationId,
            @NotBlank @Size(max = 150) String fullName,
            @NotBlank @Pattern(regexp = "^(\\+91)?[6-9][0-9]{9}$", message = "Must be a valid Indian mobile number") String phone,
            @Size(max = 20) String gender,
            @Past LocalDate dateOfBirth
    ) {}

    public record MemberResponse(
            Long id,
            Long homeLocationId,
            String homeLocationCode,
            String memberCode,
            String fullName,
            String email,
            String phone,
            String gender,
            String joinedDateIst,
            MemberStatus status
    ) {
        public static MemberResponse from(Member m) {
            return new MemberResponse(
                    m.getId(),
                    m.getHomeLocation().getId(),
                    m.getHomeLocation().getCode(),
                    m.getMemberCode(),
                    m.getFullName(),
                    m.getEmail(),
                    m.getPhone(),
                    m.getGender(),
                    IndiaTimeUtils.formatDate(m.getJoinedDate()),
                    m.getStatus()
            );
        }
    }
}
