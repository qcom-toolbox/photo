package com.qcomtoolbox.calques.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Gomme, absente des icônes Material fournies à Compose. */
val EraserIcon: ImageVector by lazy {
    ImageVector.Builder("Gomme", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            addPathNodes(
                "M14.6,3.6 L20.4,9.4 C21.2,10.2 21.2,11.4 20.4,12.2 L13.6,19 H20 C20.6,19 21,19.4 21,20 C21,20.6 20.6,21 20,21 " +
                    "H8.4 C7.9,21 7.4,20.8 7,20.4 L3.6,17 C2.8,16.2 2.8,15 3.6,14.2 L11.8,6.4 L14.6,3.6 Z " +
                    "M9.2,10.8 L5,15.6 L8.4,19 H10.8 L14.4,15.6 Z",
            ),
            fill = SolidColor(Color.Black),
            pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
        )
        .build()
}
