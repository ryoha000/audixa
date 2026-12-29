namespace Audixa.Desktop.Services;

public sealed class NaturalStringComparer : IComparer<string>
{
    public static NaturalStringComparer Instance { get; } = new();

    public int Compare(string? left, string? right)
    {
        return CompareNatural(left, right);
    }

    public static int CompareNatural(string? left, string? right)
    {
        if (ReferenceEquals(left, right))
        {
            return 0;
        }

        if (left is null)
        {
            return -1;
        }

        if (right is null)
        {
            return 1;
        }

        var leftIndex = 0;
        var rightIndex = 0;
        while (leftIndex < left.Length && rightIndex < right.Length)
        {
            if (char.IsAsciiDigit(left[leftIndex]) && char.IsAsciiDigit(right[rightIndex]))
            {
                var leftStart = leftIndex;
                var rightStart = rightIndex;
                while (leftIndex < left.Length && char.IsAsciiDigit(left[leftIndex]))
                {
                    leftIndex++;
                }

                while (rightIndex < right.Length && char.IsAsciiDigit(right[rightIndex]))
                {
                    rightIndex++;
                }

                var numberComparison = CompareDigitRuns(left, leftStart, leftIndex, right, rightStart, rightIndex);
                if (numberComparison != 0)
                {
                    return numberComparison;
                }
            }
            else
            {
                var textComparison = string.Compare(left, leftIndex, right, rightIndex, 1, StringComparison.CurrentCultureIgnoreCase);
                if (textComparison != 0)
                {
                    return textComparison;
                }

                leftIndex++;
                rightIndex++;
            }
        }

        return (left.Length - leftIndex).CompareTo(right.Length - rightIndex);
    }

    private static int CompareDigitRuns(
        string left,
        int leftStart,
        int leftEnd,
        string right,
        int rightStart,
        int rightEnd)
    {
        var leftSignificantStart = leftStart;
        while (leftSignificantStart < leftEnd - 1 && left[leftSignificantStart] == '0')
        {
            leftSignificantStart++;
        }

        var rightSignificantStart = rightStart;
        while (rightSignificantStart < rightEnd - 1 && right[rightSignificantStart] == '0')
        {
            rightSignificantStart++;
        }

        var leftSignificantLength = leftEnd - leftSignificantStart;
        var rightSignificantLength = rightEnd - rightSignificantStart;
        if (leftSignificantLength != rightSignificantLength)
        {
            return leftSignificantLength < rightSignificantLength ? -1 : 1;
        }

        for (var offset = 0; offset < leftSignificantLength; offset++)
        {
            var digitComparison = left[leftSignificantStart + offset].CompareTo(right[rightSignificantStart + offset]);
            if (digitComparison != 0)
            {
                return digitComparison;
            }
        }

        var leftLeadingZeros = leftSignificantStart - leftStart;
        var rightLeadingZeros = rightSignificantStart - rightStart;
        return leftLeadingZeros.CompareTo(rightLeadingZeros);
    }
}
