package moe.ryoha.audixa.sonos

import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

internal object SonosAudioCompatibility {
    fun prepare(
        file: File,
        cacheDirectory: File,
        onProgress: ((Long, Long) -> Unit)? = null,
        checkCancelled: (() -> Unit)? = null
    ): File {
        val info = runCatching { readWavInfo(file) }.getOrNull() ?: return file
        if (info.isSonosCompatible) return file
        require(info.audioFormat == WAVE_FORMAT_PCM) {
            "SonosはこのWAV形式に対応していません: format=${info.audioFormat}"
        }
        require(info.channels in 1..2) {
            "Sonosは${info.channels}チャンネルWAVに対応していません"
        }
        require(info.bitsPerSample in supportedPcmBitDepths) {
            "Sonos配信用に変換できないWAVビット深度です: ${info.bitsPerSample}-bit"
        }

        cacheDirectory.mkdirs()
        val targetSampleRate = sonosSampleRateFor(info.sampleRate)
        val target = File(
            cacheDirectory,
            "${file.nameWithoutExtension}-${file.cacheKey()}-${targetSampleRate}hz-16bit.wav"
        )
        if (target.exists() && target.length() > WAV_HEADER_SIZE && target.lastModified() >= file.lastModified()) {
            return target
        }

        deleteStaleTemporaryFiles(cacheDirectory, target.name)
        val temporary = File(cacheDirectory, ".${target.name}.${System.nanoTime()}.tmp")
        onProgress?.invoke(0L, info.dataSize)
        convertPcmWav(file, info, targetSampleRate, temporary, onProgress, checkCancelled)
        if (target.exists()) target.delete()
        require(temporary.renameTo(target)) {
            "Sonos配信用WAVを保存できませんでした: ${target.absolutePath}"
        }
        target.setLastModified(max(file.lastModified(), System.currentTimeMillis()))
        onProgress?.invoke(info.dataSize, info.dataSize)
        return target
    }

    private fun convertPcmWav(
        source: File,
        info: WavInfo,
        targetSampleRate: Int,
        target: File,
        onProgress: ((Long, Long) -> Unit)?,
        checkCancelled: (() -> Unit)?
    ) {
        RandomAccessFile(source, "r").use { input ->
            RandomAccessFile(target, "rw").use { output ->
                output.setLength(0)
                writeWavHeader(output, info.channels, targetSampleRate, 0)
                input.seek(info.dataOffset)

                val sourceFrameCount = info.dataSize / info.blockAlign
                val bytesPerSample = info.bitsPerSample / 8
                val inputBufferFrames = (CONVERSION_INPUT_BUFFER_BYTES / info.blockAlign).coerceAtLeast(1)
                val inputBuffer = ByteArray(inputBufferFrames * info.blockAlign)
                val outputBuffer = ByteArray(CONVERSION_OUTPUT_BUFFER_BYTES)
                val outputFrameBytes = info.channels * 2
                var currentTargetFrame = -1L
                val sums = LongArray(info.channels)
                var samplesInFrame = 0L
                var writtenFrames = 0L
                var outputBufferPosition = 0
                var processedBytes = 0L
                var nextProgressBytes = 0L

                var sourceFrame = 0L
                while (sourceFrame < sourceFrameCount) {
                    checkCancelled?.invoke()
                    val framesToRead = min(inputBufferFrames.toLong(), sourceFrameCount - sourceFrame).toInt()
                    val bytesToRead = framesToRead * info.blockAlign
                    input.readFully(inputBuffer, 0, bytesToRead)

                    repeat(framesToRead) { frameOffset ->
                        val absoluteSourceFrame = sourceFrame + frameOffset
                        val targetFrame = absoluteSourceFrame * targetSampleRate / info.sampleRate
                        if (currentTargetFrame >= 0 && targetFrame != currentTargetFrame) {
                            if (outputBufferPosition + outputFrameBytes > outputBuffer.size) {
                                output.write(outputBuffer, 0, outputBufferPosition)
                                outputBufferPosition = 0
                            }
                            outputBufferPosition = writeAveragedFrame(
                                buffer = outputBuffer,
                                position = outputBufferPosition,
                                sums = sums,
                                count = samplesInFrame,
                                sourceBits = info.bitsPerSample
                            )
                            writtenFrames += 1
                            sums.fill(0L)
                            samplesInFrame = 0L
                        }
                        currentTargetFrame = targetFrame
                        val frameByteOffset = frameOffset * info.blockAlign
                        repeat(info.channels) { channel ->
                            sums[channel] += readPcmSample(
                                buffer = inputBuffer,
                                offset = frameByteOffset + channel * bytesPerSample,
                                bitsPerSample = info.bitsPerSample
                            ).toLong()
                        }
                        samplesInFrame += 1
                    }

                    sourceFrame += framesToRead
                    processedBytes += bytesToRead
                    if (onProgress != null && processedBytes >= nextProgressBytes) {
                        onProgress.invoke(processedBytes.coerceAtMost(info.dataSize), info.dataSize)
                        nextProgressBytes = processedBytes + PROGRESS_STEP_BYTES
                    }
                }
                if (samplesInFrame > 0L) {
                    if (outputBufferPosition + outputFrameBytes > outputBuffer.size) {
                        output.write(outputBuffer, 0, outputBufferPosition)
                        outputBufferPosition = 0
                    }
                    outputBufferPosition = writeAveragedFrame(
                        buffer = outputBuffer,
                        position = outputBufferPosition,
                        sums = sums,
                        count = samplesInFrame,
                        sourceBits = info.bitsPerSample
                    )
                    writtenFrames += 1
                }
                if (outputBufferPosition > 0) {
                    output.write(outputBuffer, 0, outputBufferPosition)
                }
                patchWavHeader(output, info.channels, targetSampleRate, writtenFrames)
            }
        }
    }

    private fun writeAveragedFrame(
        buffer: ByteArray,
        position: Int,
        sums: LongArray,
        count: Long,
        sourceBits: Int
    ): Int {
        val divisor = count.coerceAtLeast(1L)
        var offset = position
        sums.forEach { sum ->
            val average = sum / divisor
            val sample16 = when {
                sourceBits > 16 -> average shr (sourceBits - 16)
                sourceBits < 16 -> average shl (16 - sourceBits)
                else -> average
            }.coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toInt()
            buffer.writeLeShort(offset, sample16)
            offset += 2
        }
        return offset
    }

    private fun readWavInfo(file: File): WavInfo {
        RandomAccessFile(file, "r").use { input ->
            require(input.readAscii(4) == "RIFF") { "WAV RIFFヘッダーが不正です" }
            input.readLeInt()
            require(input.readAscii(4) == "WAVE") { "WAV WAVEヘッダーが不正です" }

            var audioFormat: Int? = null
            var channels: Int? = null
            var sampleRate: Int? = null
            var blockAlign: Int? = null
            var bitsPerSample: Int? = null
            var dataOffset: Long? = null
            var dataSize: Long? = null

            while (input.filePointer + 8 <= input.length()) {
                val chunkId = input.readAscii(4)
                val chunkSize = input.readLeUInt()
                val chunkDataOffset = input.filePointer
                when (chunkId) {
                    "fmt " -> {
                        audioFormat = input.readLeShort()
                        channels = input.readLeShort()
                        sampleRate = input.readLeInt()
                        input.readLeInt()
                        blockAlign = input.readLeShort()
                        bitsPerSample = input.readLeShort()
                    }
                    "data" -> {
                        dataOffset = chunkDataOffset
                        dataSize = chunkSize
                    }
                }
                input.seek(chunkDataOffset + chunkSize + (chunkSize and 1L))
            }

            return WavInfo(
                audioFormat = audioFormat ?: error("WAV fmtチャンクがありません"),
                channels = channels ?: error("WAVチャンネル数が不明です"),
                sampleRate = sampleRate ?: error("WAVサンプルレートが不明です"),
                blockAlign = blockAlign ?: error("WAV blockAlignが不明です"),
                bitsPerSample = bitsPerSample ?: error("WAVビット深度が不明です"),
                dataOffset = dataOffset ?: error("WAV dataチャンクがありません"),
                dataSize = dataSize ?: error("WAV dataサイズが不明です")
            )
        }
    }

    private fun sonosSampleRateFor(sampleRate: Int): Int =
        when {
            sampleRate <= MAX_SONOS_SAMPLE_RATE -> sampleRate
            sampleRate % 48_000 == 0 -> 48_000
            sampleRate % 44_100 == 0 -> 44_100
            else -> MAX_SONOS_SAMPLE_RATE
        }

    private fun writeWavHeader(output: RandomAccessFile, channels: Int, sampleRate: Int, dataBytes: Long) {
        output.writeAscii("RIFF")
        output.writeLeInt((36L + dataBytes).coerceAtMost(UINT32_MAX).toInt())
        output.writeAscii("WAVE")
        output.writeAscii("fmt ")
        output.writeLeInt(16)
        output.writeLeShort(WAVE_FORMAT_PCM)
        output.writeLeShort(channels)
        output.writeLeInt(sampleRate)
        output.writeLeInt(sampleRate * channels * 2)
        output.writeLeShort(channels * 2)
        output.writeLeShort(16)
        output.writeAscii("data")
        output.writeLeInt(dataBytes.coerceAtMost(UINT32_MAX).toInt())
    }

    private fun patchWavHeader(output: RandomAccessFile, channels: Int, sampleRate: Int, frames: Long) {
        val dataBytes = frames * channels * 2L
        output.seek(0)
        writeWavHeader(output, channels, sampleRate, dataBytes)
    }

    private fun readPcmSample(buffer: ByteArray, offset: Int, bitsPerSample: Int): Int =
        when (bitsPerSample) {
            16 -> buffer.readLeSignedShort(offset)
            24 -> buffer.readLeSigned24(offset)
            32 -> buffer.readLeInt(offset)
            else -> error("Unsupported PCM bit depth: $bitsPerSample")
        }

    private fun deleteStaleTemporaryFiles(cacheDirectory: File, targetName: String) {
        cacheDirectory.listFiles { candidate ->
            candidate.isFile &&
                candidate.name.startsWith(".$targetName.") &&
                candidate.name.endsWith(".tmp")
        }?.forEach { candidate ->
            candidate.delete()
        }
    }

    private fun RandomAccessFile.readAscii(length: Int): String {
        val bytes = ByteArray(length)
        readFully(bytes)
        return bytes.toString(Charsets.US_ASCII)
    }

    private fun RandomAccessFile.writeAscii(value: String) {
        write(value.toByteArray(Charsets.US_ASCII))
    }

    private fun RandomAccessFile.readLeShort(): Int {
        val b0 = read()
        val b1 = read()
        if (b0 < 0 || b1 < 0) throw EOFException()
        return (b1 shl 8) or b0
    }

    private fun RandomAccessFile.readLeSignedShort(): Int {
        val value = readLeShort()
        return if (value and 0x8000 != 0) value or -0x10000 else value
    }

    private fun RandomAccessFile.readLeSigned24(): Int {
        val b0 = read()
        val b1 = read()
        val b2 = read()
        if (b0 < 0 || b1 < 0 || b2 < 0) throw EOFException()
        val value = (b2 shl 16) or (b1 shl 8) or b0
        return if (value and 0x800000 != 0) value or -0x1000000 else value
    }

    private fun RandomAccessFile.readLeInt(): Int {
        val b0 = read()
        val b1 = read()
        val b2 = read()
        val b3 = read()
        if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) throw EOFException()
        return (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
    }

    private fun RandomAccessFile.readLeUInt(): Long =
        readLeInt().toLong() and 0xffff_ffffL

    private fun ByteArray.readLeSignedShort(offset: Int): Int {
        val value = (this[offset].toInt() and 0xff) or ((this[offset + 1].toInt() and 0xff) shl 8)
        return if (value and 0x8000 != 0) value or -0x10000 else value
    }

    private fun ByteArray.readLeSigned24(offset: Int): Int {
        val value = (this[offset].toInt() and 0xff) or
            ((this[offset + 1].toInt() and 0xff) shl 8) or
            ((this[offset + 2].toInt() and 0xff) shl 16)
        return if (value and 0x800000 != 0) value or -0x1000000 else value
    }

    private fun ByteArray.readLeInt(offset: Int): Int =
        (this[offset].toInt() and 0xff) or
            ((this[offset + 1].toInt() and 0xff) shl 8) or
            ((this[offset + 2].toInt() and 0xff) shl 16) or
            ((this[offset + 3].toInt() and 0xff) shl 24)

    private fun ByteArray.writeLeShort(offset: Int, value: Int) {
        this[offset] = (value and 0xff).toByte()
        this[offset + 1] = ((value ushr 8) and 0xff).toByte()
    }

    private fun RandomAccessFile.writeLeShort(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
    }

    private fun RandomAccessFile.writeLeInt(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff)
        write((value ushr 24) and 0xff)
    }

    private fun File.cacheKey(): String {
        val text = "$absolutePath:${length()}:${lastModified()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private data class WavInfo(
        val audioFormat: Int,
        val channels: Int,
        val sampleRate: Int,
        val blockAlign: Int,
        val bitsPerSample: Int,
        val dataOffset: Long,
        val dataSize: Long
    ) {
        val isSonosCompatible: Boolean =
            audioFormat == WAVE_FORMAT_PCM &&
                channels in 1..2 &&
                sampleRate <= MAX_SONOS_SAMPLE_RATE &&
                bitsPerSample == 16
    }

    private const val WAVE_FORMAT_PCM = 1
    private const val MAX_SONOS_SAMPLE_RATE = 48_000
    private const val WAV_HEADER_SIZE = 44L
    private const val UINT32_MAX = 0xffff_ffffL
    private const val CONVERSION_INPUT_BUFFER_BYTES = 1024 * 1024
    private const val CONVERSION_OUTPUT_BUFFER_BYTES = 512 * 1024
    private const val PROGRESS_STEP_BYTES = 1024 * 1024L
    private val supportedPcmBitDepths = setOf(16, 24, 32)
}
