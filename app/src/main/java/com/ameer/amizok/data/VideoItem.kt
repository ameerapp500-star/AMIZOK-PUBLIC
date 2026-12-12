package com.ameer.amizok.data

data class VideoItem(
    val id: String,
    val creator: String,
    val handle: String,
    val caption: String,
    val music: String,
    val likes: String,
    val comments: String,
    val shares: String,
    val backgroundStart: Long,
    val backgroundEnd: Long,
    val videoUri: String? = null,
    val likedByMe: Boolean = false,
    val mediaType: String = "video"
)

object DemoVideos {
    val items = listOf(
        VideoItem("1", "AMIZOK Creator", "@amizok", "أهلاً بيكم بعالم AMIZOK ✨", "الصوت الأصلي - AMIZOK", "128K", "2,430", "8,120", 0xFF32104D, 0xFF101D43),
        VideoItem("2", "Travel Moments", "@travel.moments", "كل يوم مكان جديد وحكاية جديدة 🌍", "رحلة حول العالم", "86K", "1,204", "4,030", 0xFF064B55, 0xFF13233F),
        VideoItem("3", "Daily Vibes", "@daily.vibes", "شارك لحظتك وخلي العالم يشوفها ❤️", "الصوت الأصلي", "54K", "892", "2,710", 0xFF713047, 0xFF25152F)
    )
}
