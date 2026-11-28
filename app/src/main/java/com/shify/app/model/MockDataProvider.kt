package com.shify.app.model

object MockDataProvider {

    val FILE_SUNSET = FileItem(
        id = "file_sunset",
        name = "sunset_goa_0412",
        extension = "jpg",
        sizeBytes = 3_984_588L, // 3.8 MB
        family = FileFamily.IMAGE,
        specs = listOf(
            FileSpecRow("TYPE", "JPEG · Image"),
            FileSpecRow("SIZE", "4032 × 3024 px"),
            FileSpecRow("WEIGHT", "3.8 MB"),
            FileSpecRow("COLOR", "sRGB · 24-bit"),
            FileSpecRow("META", "14 EXIF fields"),
            FileSpecRow("TRAITS", "Lossy · no alpha")
        )
    )

    val FILE_STREET_FOOD = FileItem(
        id = "file_street_food",
        name = "street_food",
        extension = "png",
        sizeBytes = 4_404_019L, // 4.2 MB
        family = FileFamily.IMAGE,
        specs = listOf(
            FileSpecRow("TYPE", "PNG · Image"),
            FileSpecRow("SIZE", "2048 × 2048 px"),
            FileSpecRow("WEIGHT", "4.2 MB"),
            FileSpecRow("COLOR", "Display P3 · 24-bit"),
            FileSpecRow("META", "4 PNG chunks"),
            FileSpecRow("TRAITS", "Lossless · with alpha")
        )
    )

    val FILE_MENU_SCAN = FileItem(
        id = "file_menu_scan",
        name = "menu_scan",
        extension = "jpg",
        sizeBytes = 2_202_009L, // 2.1 MB
        family = FileFamily.IMAGE,
        specs = listOf(
            FileSpecRow("TYPE", "JPEG · Image"),
            FileSpecRow("SIZE", "1800 × 2400 px"),
            FileSpecRow("WEIGHT", "2.1 MB"),
            FileSpecRow("COLOR", "sRGB · 24-bit"),
            FileSpecRow("META", "8 EXIF fields"),
            FileSpecRow("TRAITS", "Lossy · no alpha")
        )
    )

    val FILE_VOICE_MEMO = FileItem(
        id = "file_voice_memo",
        name = "voice_memo_07",
        extension = "wav",
        sizeBytes = 42_991_616L, // 41 MB
        family = FileFamily.AUDIO,
        specs = listOf(
            FileSpecRow("TYPE", "WAV · Audio"),
            FileSpecRow("DURATION", "03:42"),
            FileSpecRow("WEIGHT", "41 MB"),
            FileSpecRow("CODEC", "Linear PCM 24-bit"),
            FileSpecRow("SAMPLE RATE", "48.0 kHz"),
            FileSpecRow("TRAITS", "Stereo 2.0 · lossless")
        )
    )

    val FILE_TRIP_REEL = FileItem(
        id = "file_trip_reel",
        name = "trip_reel",
        extension = "mov",
        sizeBytes = 222_298_112L, // 212 MB
        family = FileFamily.VIDEO,
        specs = listOf(
            FileSpecRow("TYPE", "QuickTime · Video"),
            FileSpecRow("DURATION", "01:14"),
            FileSpecRow("WEIGHT", "212 MB"),
            FileSpecRow("RESOLUTION", "3840 × 2160 @ 60fps"),
            FileSpecRow("CODEC", "Apple ProRes 422 HQ"),
            FileSpecRow("TRAITS", "4K UHD · stereo audio")
        )
    )

    val FILE_ALBUM_CUT = FileItem(
        id = "file_album_cut",
        name = "album_cut",
        extension = "flac",
        sizeBytes = 29_360_128L, // 28 MB
        family = FileFamily.AUDIO,
        specs = listOf(
            FileSpecRow("TYPE", "FLAC · Audio"),
            FileSpecRow("DURATION", "04:18"),
            FileSpecRow("WEIGHT", "28 MB"),
            FileSpecRow("CODEC", "Free Lossless Audio Codec"),
            FileSpecRow("SAMPLE RATE", "96.0 kHz / 24-bit"),
            FileSpecRow("TRAITS", "Audiophile master")
        )
    )

    val SAMPLE_QUEUE = listOf(
        FILE_SUNSET,
        FILE_STREET_FOOD,
        FILE_MENU_SCAN
    )

    val INITIAL_LOG_RECORDS = listOf(
        ConversionJobRecord(
            id = "rec_1",
            filename = "sunset_goa_0412.jpg",
            pair = "JPG→WEBP",
            sizes = "3.8→1.1 MB",
            time = "14:02",
            family = FileFamily.IMAGE,
            isToday = true
        ),
        ConversionJobRecord(
            id = "rec_2",
            filename = "voice_memo_07.wav",
            pair = "WAV→FLAC",
            sizes = "41→22 MB",
            time = "13:40",
            family = FileFamily.AUDIO,
            isToday = true
        ),
        ConversionJobRecord(
            id = "rec_3",
            filename = "menu_scan.jpg",
            pair = "JPG→WEBP",
            sizes = "Failed",
            time = "RETRY",
            family = FileFamily.IMAGE,
            isFailed = true,
            failReason = "corrupt header",
            isToday = true
        ),
        ConversionJobRecord(
            id = "rec_4",
            filename = "trip_reel.mov",
            pair = "MOV→MP4",
            sizes = "212→64 MB",
            time = "19:15",
            family = FileFamily.VIDEO,
            isToday = false
        ),
        ConversionJobRecord(
            id = "rec_5",
            filename = "album_cut.flac",
            pair = "FLAC→MP3",
            sizes = "28→6.4 MB",
            time = "11:08",
            family = FileFamily.AUDIO,
            isToday = false
        )
    )

    fun getFileById(id: String): FileItem {
        return listOf(FILE_SUNSET, FILE_STREET_FOOD, FILE_MENU_SCAN, FILE_VOICE_MEMO, FILE_TRIP_REEL, FILE_ALBUM_CUT)
            .find { it.id == id } ?: FILE_SUNSET
    }
}
