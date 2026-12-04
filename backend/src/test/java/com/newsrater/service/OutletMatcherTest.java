package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.repository.OutletRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OutletMatcherTest {

    @Test
    void fullHostMatchesAbcBeforeTheRegistrableDomain() {
        Outlet abc = new Outlet("abcnews.go.com", "ABC News", Bias.LEAN_LEFT);
        Outlet fox = new Outlet("foxnews.com", "Fox News", Bias.RIGHT);
        OutletRepository outlets = mock(OutletRepository.class);
        when(outlets.findByDomain(anyString())).thenReturn(Optional.empty());
        when(outlets.findByDomain("abcnews.go.com")).thenReturn(Optional.of(abc));
        when(outlets.findByDomain("foxnews.com")).thenReturn(Optional.of(fox));
        OutletMatcher matcher = new OutletMatcher(outlets);

        assertThat(matcher.match("https://abcnews.go.com/Politics/senate-vote")).contains(abc);
        assertThat(matcher.match("https://espn.go.com/nfl/story")).isEmpty();
        assertThat(matcher.match("https://video.foxnews.com/v/1")).contains(fox);
    }
}
