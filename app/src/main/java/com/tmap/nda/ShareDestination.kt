package com.tmap.nda

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

// 최근 목적지/즐겨찾기를 문자·카톡 등으로 공유. 받는 사람은 앱 없이 지도 링크로 볼 수 있음.
object ShareDestination {
    // 12/30 재억 요청: 링크로 보낼지, 주소 글자만 복사할지 먼저 물어봄. #문제시 원복: share()를 지우고 shareLink를 share로
    fun share(context: Context, entry: HistoryEntry) {
        android.app.AlertDialog.Builder(context, R.style.RoundedDialogTheme)
            .setTitle("\"${entry.name}\" 공유하기")
            .setItems(arrayOf("링크로 공유", "주소 복사")) { _, which ->
                if (which == 0) shareLink(context, entry) else copyAddress(context, entry)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun copyAddress(context: Context, entry: HistoryEntry) {
        val hasAddr = entry.addr.isNotBlank()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("주소", if (hasAddr) entry.addr else entry.name))
        val msg = if (hasAddr) "주소를 복사했어요" else "저장된 주소가 없어 이름을 복사했어요"
        GlassToast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    private fun shareLink(context: Context, entry: HistoryEntry) {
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
