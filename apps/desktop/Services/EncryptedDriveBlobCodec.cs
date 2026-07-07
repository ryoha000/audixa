using System.Buffers.Binary;
using System.Security.Cryptography;
using System.Text;

namespace Audixa.Desktop.Services;

public static class EncryptedDriveBlobCodec
{
    public const int KeySizeBytes = 32;
    public const int NonceSizeBytes = 12;
    public const int TagSizeBytes = 16;
    public const int MaxChunkPlaintextBytes = 1024 * 1024;
    public const string ObjectFileExtension = ".adb";

    private static readonly byte[] Magic = Encoding.ASCII.GetBytes("AUDIXA-DBLOB-V1\n");

    public static string CreateOpaqueObjectName()
    {
        return $"audixa-object-{Guid.NewGuid():N}{ObjectFileExtension}";
    }

    public static bool IsOpaqueObjectName(string? name)
    {
        return !string.IsNullOrWhiteSpace(name) &&
            name.StartsWith("audixa-object-", StringComparison.Ordinal) &&
            name.EndsWith(ObjectFileExtension, StringComparison.Ordinal);
    }

    public static byte[] CreateKey()
    {
        return RandomNumberGenerator.GetBytes(KeySizeBytes);
    }

    public static void ValidateKey(ReadOnlySpan<byte> key)
    {
        if (key.Length != KeySizeBytes)
        {
            AppLog.Error("Audixa Drive key validation failed", null, new Dictionary<string, object?>
            {
                ["actualByteLength"] = key.Length,
                ["requiredByteLength"] = KeySizeBytes
            });
            throw new InvalidOperationException($"Audixa Drive key must be exactly {KeySizeBytes} bytes.");
        }
    }

    public static async Task EncryptAsync(
        Stream plaintext,
        Stream encrypted,
        ReadOnlyMemory<byte> key,
        CancellationToken cancellationToken = default)
    {
        var chunkCount = 0;
        var plaintextBytes = 0L;
        AppLog.Info("Encrypted Drive blob encryption started");
        try
        {
            ValidateKey(key.Span);
            await encrypted.WriteAsync(Magic, cancellationToken);

            var plaintextBuffer = new byte[MaxChunkPlaintextBytes];
            var nonce = new byte[NonceSizeBytes];
            using var aes = new AesGcm(key.Span, TagSizeBytes);

            while (true)
            {
                var read = await ReadAtLeastOneChunkAsync(plaintext, plaintextBuffer, cancellationToken);
                if (read == 0)
                {
                    break;
                }

                RandomNumberGenerator.Fill(nonce);
                var ciphertext = new byte[read];
                var tag = new byte[TagSizeBytes];
                aes.Encrypt(nonce, plaintextBuffer.AsSpan(0, read), ciphertext, tag);

                var chunkLength = new byte[4];
                BinaryPrimitives.WriteUInt32BigEndian(chunkLength, (uint)read);
                await encrypted.WriteAsync(chunkLength, cancellationToken);
                await encrypted.WriteAsync(nonce, cancellationToken);
                await encrypted.WriteAsync(ciphertext, cancellationToken);
                await encrypted.WriteAsync(tag, cancellationToken);
                chunkCount++;
                plaintextBytes += read;
            }

            AppLog.Info("Encrypted Drive blob encryption completed", new Dictionary<string, object?>
            {
                ["chunkCount"] = chunkCount,
                ["plaintextBytes"] = plaintextBytes
            });
        }
        catch (Exception ex)
        {
            AppLog.Error("Encrypted Drive blob encryption failed", ex, new Dictionary<string, object?>
            {
                ["chunkCount"] = chunkCount,
                ["plaintextBytes"] = plaintextBytes
            });
            throw;
        }
    }

    public static async Task DecryptAsync(
        Stream encrypted,
        Stream plaintext,
        ReadOnlyMemory<byte> key,
        CancellationToken cancellationToken = default)
    {
        var chunkCount = 0;
        var plaintextBytes = 0L;
        AppLog.Info("Encrypted Drive blob decryption started");
        try
        {
            ValidateKey(key.Span);
            var header = new byte[Magic.Length];
            await ReadExactlyOrThrowAsync(encrypted, header, "encrypted blob header", cancellationToken);
            if (!header.AsSpan().SequenceEqual(Magic))
            {
                throw new InvalidOperationException("Input is not an Audixa encrypted Drive blob.");
            }

            using var aes = new AesGcm(key.Span, TagSizeBytes);
            var chunkLength = new byte[4];
            while (await TryReadChunkLengthAsync(encrypted, chunkLength, cancellationToken))
            {
                var plaintextLength = BinaryPrimitives.ReadUInt32BigEndian(chunkLength);
                if (plaintextLength > MaxChunkPlaintextBytes)
                {
                    throw new InvalidDataException($"Encrypted blob chunk is too large: {plaintextLength} bytes.");
                }

                var nonce = new byte[NonceSizeBytes];
                await ReadExactlyOrThrowAsync(encrypted, nonce, "encrypted blob nonce", cancellationToken);
                var ciphertextAndTag = new byte[plaintextLength + TagSizeBytes];
                await ReadExactlyOrThrowAsync(encrypted, ciphertextAndTag, "encrypted blob chunk", cancellationToken);

                var plaintextChunk = new byte[plaintextLength];
                try
                {
                    aes.Decrypt(
                        nonce,
                        ciphertextAndTag.AsSpan(0, (int)plaintextLength),
                        ciphertextAndTag.AsSpan((int)plaintextLength, TagSizeBytes),
                        plaintextChunk);
                }
                catch (CryptographicException error)
                {
                    throw new InvalidDataException("Encrypted Drive blob authentication failed.", error);
                }

                await plaintext.WriteAsync(plaintextChunk, cancellationToken);
                chunkCount++;
                plaintextBytes += plaintextLength;
            }

            AppLog.Info("Encrypted Drive blob decryption completed", new Dictionary<string, object?>
            {
                ["chunkCount"] = chunkCount,
                ["plaintextBytes"] = plaintextBytes
            });
        }
        catch (Exception ex)
        {
            AppLog.Error("Encrypted Drive blob decryption failed", ex, new Dictionary<string, object?>
            {
                ["chunkCount"] = chunkCount,
                ["plaintextBytes"] = plaintextBytes
            });
            throw;
        }
    }

    public static async Task<bool> HasMagicAsync(Stream stream, CancellationToken cancellationToken = default)
    {
        var buffer = new byte[Magic.Length];
        var read = await FillBufferAsync(stream, buffer, cancellationToken);
        return read == Magic.Length && buffer.AsSpan().SequenceEqual(Magic);
    }

    private static async Task<int> ReadAtLeastOneChunkAsync(Stream stream, byte[] buffer, CancellationToken cancellationToken)
    {
        var total = 0;
        while (total < buffer.Length)
        {
            var read = await stream.ReadAsync(buffer.AsMemory(total, buffer.Length - total), cancellationToken);
            if (read == 0)
            {
                break;
            }

            total += read;
        }

        return total;
    }

    private static async Task<bool> TryReadChunkLengthAsync(Stream stream, byte[] buffer, CancellationToken cancellationToken)
    {
        var read = await FillBufferAsync(stream, buffer, cancellationToken);
        if (read == 0)
        {
            return false;
        }

        if (read != buffer.Length)
        {
            throw new EndOfStreamException("Encrypted Drive blob ended inside a chunk length field.");
        }

        return true;
    }

    private static async Task ReadExactlyOrThrowAsync(Stream stream, byte[] buffer, string label, CancellationToken cancellationToken)
    {
        var read = await FillBufferAsync(stream, buffer, cancellationToken);
        if (read != buffer.Length)
        {
            throw new EndOfStreamException($"Encrypted Drive blob ended while reading {label}.");
        }
    }

    private static async Task<int> FillBufferAsync(Stream stream, byte[] buffer, CancellationToken cancellationToken)
    {
        var total = 0;
        while (total < buffer.Length)
        {
            var read = await stream.ReadAsync(buffer.AsMemory(total, buffer.Length - total), cancellationToken);
            if (read == 0)
            {
                break;
            }

            total += read;
        }

        return total;
    }
}
