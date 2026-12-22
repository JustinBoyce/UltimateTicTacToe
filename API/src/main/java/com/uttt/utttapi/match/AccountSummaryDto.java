package com.uttt.utttapi.match;

import java.util.List;

import com.uttt.utttapi.auth.AuthUserDto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AccountSummaryDto {
    private AuthUserDto user;
    private AccountStatsDto stats;
    private List<MatchHistoryItemDto> recentMatches;
    private boolean hasMore;
}
