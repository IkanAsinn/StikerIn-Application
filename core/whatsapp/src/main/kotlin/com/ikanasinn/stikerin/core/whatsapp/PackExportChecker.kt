package com.ikanasinn.stikerin.core.whatsapp

import com.ikanasinn.stikerin.core.model.PackWithStickers
import java.io.File
import javax.inject.Inject

interface PackChecker {
    /** Returns the rule violations for [pack]; empty means it can be sent to WhatsApp. */
    fun check(pack: PackWithStickers): List<PackIssue>
}

/** Builds a [PackCandidate] from stored files and runs [PackValidator]. */
class PackExportChecker @Inject constructor(
    private val imageInfoReader: ImageInfoReader,
) : PackChecker {
    override fun check(pack: PackWithStickers): List<PackIssue> {
        val candidate = PackCandidate(
            identifier = pack.pack.whatsAppId,
            name = pack.pack.name,
            publisher = pack.pack.author,
            isAnimated = pack.pack.isAnimated,
            tray = pack.pack.trayIconPath?.let { imageInfoReader.read(File(it)) },
            stickers = pack.stickers.map { sticker ->
                StickerCandidate(
                    emojis = sticker.emojis,
                    image = sticker.renderedPath?.let { imageInfoReader.read(File(it)) },
                )
            },
        )
        return PackValidator.validate(candidate)
    }
}
