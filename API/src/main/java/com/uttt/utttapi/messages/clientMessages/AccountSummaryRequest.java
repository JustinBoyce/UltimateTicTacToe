package com.uttt.utttapi.messages.clientMessages;

import lombok.Data;

@Data
public class AccountSummaryRequest {
    private Integer historyLimit;
    private Integer historyOffset;
}
