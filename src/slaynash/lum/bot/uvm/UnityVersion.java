package slaynash.lum.bot.uvm;

import java.util.regex.Pattern;

public record UnityVersion(String stream, String version, String fullVersion, String downloadUrl,
                           String downloadUrlIl2CppWin)
{

    private static final Pattern validVersionPattern = Pattern.compile(
        "^(?:[3-5]\\.\\d"
            + "|20(1[7-9]|2\\d)\\.[1-4]"
            + "|(?:[6-9]\\d{3}|[1-9]\\d{4,})\\.\\d+)"
            + "\\.\\d+(?:[ab]\\d+)?$");

    public static boolean isValid(String version) {
        return validVersionPattern.matcher(version).matches();
    }

    public static int compare(String left, String right) {
        int[] leftParts = getNumbers(left);
        int[] rightParts = getNumbers(right);

        float leftValue = leftParts[0] * 10000L + leftParts[1] * 100L + leftParts[2] + (leftParts.length > 3 ? leftParts[3] / 100f : 0);
        float rightValue = rightParts[0] * 10000L + rightParts[1] * 100L + rightParts[2] + (rightParts.length > 3 ? rightParts[3] / 100f : 0);

        return Float.compare(leftValue, rightValue);
    }

    private static int[] getNumbers(String version) {
        version = version.replaceAll("[^\\d]", ".");

        String[] parts = version.split("\\.");
        int[] numbers = new int[parts.length];
        for (int i = 0; i < parts.length; i++)
            numbers[i] = Integer.parseInt(parts[i]);

        return numbers;
    }

    public static boolean isOverOrEqual(String currentVersion, String[] validVersions) {
        if (validVersions == null || validVersions.length == 0)
            return true;

        int[] currentParts = getNumbers(currentVersion);
        for (String validVersion : validVersions) {
            int[] validParts = getNumbers(validVersion);

            if (currentParts[0] >= validParts[0] &&
                currentParts[1] >= validParts[1] &&
                currentParts[2] >= validParts[2])
                return true;
        }

        return false;
    }

    public static class Comparator implements java.util.Comparator<String> {
        @Override
        public int compare(String left, String right) {
            return UnityVersion.compare(left, right);
        }
    }

}
