/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.milink

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import io.github.n0rthisle.applepods.R
import java.util.WeakHashMap

internal object MiLinkSpatialAudioPanel {
    private data class Button(val hostLabel: String, val label: Int, val icon: Int)

    private val buttons = listOf(
        Button("off", R.string.spatial_audio_off, R.drawable.ic_spatial_audio_off),
        Button("spatial", R.string.spatial_audio_fixed, R.drawable.ic_spatial_audio_fixed),
        Button("head_tracking", R.string.spatial_audio_head_tracking, R.drawable.ic_spatial_audio_head_tracking),
    )

    private data class Original(val index: Int, val label: Int, val icon: Drawable.ConstantState)
    private val originals = WeakHashMap<ViewGroup, List<Original>>()

    fun bind(
        card: ViewGroup,
        airPods: Boolean,
        setIcon: (ImageView, Context, Int) -> Unit,
    ) {
        val saved = originals[card]
        if (airPods == (saved != null) || card.childCount != buttons.size) return
        val host = card.context
        fun id(name: String, type: String) = host.resources.getIdentifier(name, type, host.packageName)
        val textId = id("tools_text", "id")
        val iconId = id("tools_icon", "id")
        val items = List(card.childCount) { card.getChildAt(it) }
        val titles = items.map { it.findViewById<TextView>(textId) ?: return }
        val icons = items.map { it.findViewById<ImageView>(iconId) ?: return }

        // A detail view can be rebound to a different headset.
        if (saved != null) {
            saved.forEachIndexed { index, original ->
                titles[index].setText(original.label)
                titles[index].contentDescription = titles[index].text
                icons[index].setImageDrawable(original.icon.newDrawable(host.resources))
            }
            saved.indices.sortedBy { saved[it].index }.forEach { card.bringChildToFront(items[it]) }
            originals.remove(card)
            return
        }

        val order = buttons.map { button ->
            val label = id("circulate_headset_control_mi_audio_effect_${button.hostLabel}", "string")
            if (label == 0) return
            val index = titles.indices.singleOrNull { titles[it].text.toString() == host.getString(label) }
                ?: return
            Original(index, label, icons[index].drawable?.constantState ?: return)
        }
        if (order.distinctBy { it.index }.size != buttons.size) return
        val app = host.createPackageContext(MiLinkAirPodsBridgeContract.APPLEPODS_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
        val labels = buttons.map { app.getString(it.label) }
        originals[card] = order
        // Move whole views. MiLink selects by its private list and each listener captures its mode.
        order.forEachIndexed { position, original ->
            val index = original.index
            titles[index].text = labels[position]
            titles[index].contentDescription = labels[position]
            setIcon(icons[index], app, buttons[position].icon)
            card.bringChildToFront(items[index])
        }
    }
}
