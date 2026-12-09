package com.municipality.vendorpermit.util;

import com.municipality.vendorpermit.exception.BusinessRuleException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MapLinkParser {

    private static final Pattern AT_COORDS = Pattern.compile("@(-?\\d+(?:\\.\\d+)?),(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern QUERY_COORDS = Pattern.compile("[?&](?:q|ll|query)=(-?\\d+(?:\\.\\d+)?)(?:,|%2C)\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern BANG_COORDS = Pattern.compile("!3d(-?\\d+(?:\\.\\d+)?)!4d(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern PLAIN_COORDS = Pattern.compile("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\s*$");

    private MapLinkParser() {
    }

    public static double[] parseCoordinates(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String trimmed = input.trim();

        for (Pattern pattern : new Pattern[]{AT_COORDS, QUERY_COORDS, BANG_COORDS, PLAIN_COORDS}) {
            Matcher matcher = pattern.matcher(trimmed);
            if (matcher.find()) {
                double lat = Double.parseDouble(matcher.group(1));
                double lon = Double.parseDouble(matcher.group(2));
                validateRange(lat, lon);
                return new double[]{round6(lat), round6(lon)};
            }
        }
        throw new BusinessRuleException(
                "Could not extract coordinates from the Google Maps link. Paste a URL containing @lat,lng or ?q=lat,lng, or type latitude and longitude directly.");
    }

    public static void validateRange(Double lat, Double lon) {
        if (lat == null || lon == null) {
            return;
        }
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            throw new BusinessRuleException("Coordinates out of range: latitude must be -90..90 and longitude -180..180.");
        }
    }

    private static double round6(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }
}
