package com.tmap.nda

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

// 최근 목적지/즐겨찾기를 문자·카톡 등으로 공유. 받는 사람은 앱 없이 지도 링크로 볼 수 있음.
object ShareDestination {
    fun share(context: Context, entry: HistoryEntry) {
        // 링크 규격이 "이름,위도,경도"라 이름 안의 쉼표는 빼야 함
        val linkName = Uri.encode(entry.name.replace(",", " "))
        val text = buildString {
            append(entry.name)
            if (entry.addr.isNotBlank()) append('\n').append(entry.addr)
            append("\nhttps://map.kakao.com/link/map/").append(linkName)
            append(',').append(entry.lat).append(',').append(entry.lon)
        }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        try {
            context.startActivity(Intent.createChooser(send, "공유하기"))
        } catch (e: Exception) {
            GlassToast.makeText(context, "공유할 앱을 찾지 못했어요", Toast.LENGTH_SHORT).show()
        }
    }
}
