package com.uttt.utttapi.match;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AccountStatsDto {
    private MatchStatsBucketDto overall;
    private MatchStatsBucketDto pvp;
    private MatchStatsBucketDto ai;

    public static AccountStatsDto empty() {
        return new AccountStatsDto(
                MatchStatsBucketDto.empty(),
                MatchStatsBucketDto.empty(),
                MatchStatsBucketDto.empty());
    }
}
