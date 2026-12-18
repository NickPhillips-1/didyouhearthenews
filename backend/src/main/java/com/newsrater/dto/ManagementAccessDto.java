package com.newsrater.dto;

import java.util.List;

public record ManagementAccessDto(boolean signedIn, boolean admin, boolean writesEnabled) {
}
