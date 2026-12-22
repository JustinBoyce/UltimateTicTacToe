package com.uttt.utttapi.match;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MatchStatsBucketDto {
    private int played;
    private int wins;
    private int losses;
    private int draws;

    public static MatchStatsBucketDto of(int wins, int losses, int draws) {
        return new MatchStatsBucketDto(wins + losses + draws, wins, losses, draws);
    }

    public static MatchStatsBucketDto empty() {
        return new MatchStatsBucketDto(0, 0, 0, 0);
    }
}
