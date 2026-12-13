package com.newsrater.office;

/** Official roster pages. Court portraits are on the biographies page; the short about page has none. */
public final class OfficeUrls {

    public static final String EXECUTIVE = "https://www.whitehouse.gov/administration/";
    public static final String CABINET = "https://www.whitehouse.gov/administration/cabinet/";
    public static final String COURT = "https://www.supremecourt.gov/about/biographies.aspx";
    public static final int CONGRESS_PAGE = 250;

    private OfficeUrls() {
    }

    public static String congress(int offset) {
        return "https://api.congress.gov/v3/member?currentMember=true&format=json&limit="
                + CONGRESS_PAGE + "&offset=" + offset;
    }
}
