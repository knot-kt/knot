package dev.knotkt.design.m3

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Pure Kotlin Material Symbols style vector icons (24.dp viewport) with zero external
 * font or drawable resource dependencies so they render identically on Android, JVM, and Previews.
 */
object KnotIcons {

    val PlazaFilled: ImageVector by lazy {
        icon("PlazaFilled") {
            moveTo(4f, 4f)
            lineTo(11f, 4f)
            lineTo(11f, 11f)
            lineTo(4f, 11f)
            close()
            moveTo(13f, 4f)
            lineTo(20f, 4f)
            lineTo(20f, 11f)
            lineTo(13f, 11f)
            close()
            moveTo(4f, 13f)
            lineTo(11f, 13f)
            lineTo(11f, 20f)
            lineTo(4f, 20f)
            close()
            moveTo(13f, 13f)
            lineTo(20f, 13f)
            lineTo(20f, 20f)
            lineTo(13f, 20f)
            close()
        }
    }

    val PlazaOutlined: ImageVector by lazy {
        icon("PlazaOutlined") {
            moveTo(4f, 4f)
            lineTo(11f, 4f)
            lineTo(11f, 11f)
            lineTo(4f, 11f)
            close()
            moveTo(6f, 6f)
            lineTo(6f, 9f)
            lineTo(9f, 9f)
            lineTo(9f, 6f)
            close()
            moveTo(13f, 4f)
            lineTo(20f, 4f)
            lineTo(20f, 11f)
            lineTo(13f, 11f)
            close()
            moveTo(15f, 6f)
            lineTo(15f, 9f)
            lineTo(18f, 9f)
            lineTo(18f, 6f)
            close()
            moveTo(4f, 13f)
            lineTo(11f, 13f)
            lineTo(11f, 20f)
            lineTo(4f, 20f)
            close()
            moveTo(6f, 15f)
            lineTo(6f, 18f)
            lineTo(9f, 18f)
            lineTo(9f, 15f)
            close()
            moveTo(13f, 13f)
            lineTo(20f, 13f)
            lineTo(20f, 20f)
            lineTo(13f, 20f)
            close()
            moveTo(15f, 15f)
            lineTo(15f, 18f)
            lineTo(18f, 18f)
            lineTo(18f, 15f)
            close()
        }
    }

    val ChatFilled: ImageVector by lazy {
        icon("ChatFilled") {
            moveTo(20f, 2f)
            lineTo(4f, 2f)
            curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f)
            lineTo(2f, 22f)
            lineTo(6f, 18f)
            lineTo(20f, 18f)
            curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f)
            lineTo(22f, 4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f)
            close()
        }
    }

    val ChatOutlined: ImageVector by lazy {
        icon("ChatOutlined") {
            moveTo(20f, 2f)
            lineTo(4f, 2f)
            curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f)
            lineTo(2f, 22f)
            lineTo(6f, 18f)
            lineTo(20f, 18f)
            curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f)
            lineTo(22f, 4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f)
            close()
            moveTo(20f, 16f)
            lineTo(5.17f, 16f)
            lineTo(4f, 17.17f)
            lineTo(4f, 4f)
            lineTo(20f, 4f)
            lineTo(20f, 16f)
            close()
        }
    }

    val BellFilled: ImageVector by lazy {
        icon("BellFilled") {
            moveTo(12f, 22f)
            curveTo(13.1f, 22f, 14f, 21.1f, 14f, 20f)
            lineTo(10f, 20f)
            curveTo(10f, 21.1f, 10.9f, 22f, 12f, 22f)
            close()
            moveTo(18f, 16f)
            lineTo(18f, 11f)
            curveTo(18f, 7.93f, 16.36f, 5.36f, 13.5f, 4.68f)
            lineTo(13.5f, 4f)
            curveTo(13.5f, 3.17f, 12.83f, 2.5f, 12f, 2.5f)
            curveTo(11.17f, 2.5f, 10.5f, 3.17f, 10.5f, 4f)
            lineTo(10.5f, 4.68f)
            curveTo(7.63f, 5.36f, 6f, 7.92f, 6f, 11f)
            lineTo(6f, 16f)
            lineTo(4f, 18f)
            lineTo(4f, 19f)
            lineTo(20f, 19f)
            lineTo(20f, 18f)
            lineTo(18f, 16f)
            close()
        }
    }

    val BellOutlined: ImageVector by lazy {
        icon("BellOutlined") {
            moveTo(12f, 22f)
            curveTo(13.1f, 22f, 14f, 21.1f, 14f, 20f)
            lineTo(10f, 20f)
            curveTo(10f, 21.1f, 10.9f, 22f, 12f, 22f)
            close()
            moveTo(18f, 16f)
            lineTo(18f, 11f)
            curveTo(18f, 7.93f, 16.36f, 5.36f, 13.5f, 4.68f)
            lineTo(13.5f, 4f)
            curveTo(13.5f, 3.17f, 12.83f, 2.5f, 12f, 2.5f)
            curveTo(11.17f, 2.5f, 10.5f, 3.17f, 10.5f, 4f)
            lineTo(10.5f, 4.68f)
            curveTo(7.63f, 5.36f, 6f, 7.92f, 6f, 11f)
            lineTo(6f, 16f)
            lineTo(4f, 18f)
            lineTo(4f, 19f)
            lineTo(20f, 19f)
            lineTo(20f, 18f)
            lineTo(18f, 16f)
            close()
            moveTo(16f, 17f)
            lineTo(8f, 17f)
            lineTo(8f, 11f)
            curveTo(8f, 8.52f, 9.51f, 6.5f, 12f, 6.5f)
            curveTo(14.49f, 6.5f, 16f, 8.52f, 16f, 11f)
            lineTo(16f, 17f)
            close()
        }
    }

    val PersonFilled: ImageVector by lazy {
        icon("PersonFilled") {
            moveTo(12f, 12f)
            curveTo(14.21f, 12f, 16f, 10.21f, 16f, 8f)
            curveTo(16f, 5.79f, 14.21f, 4f, 12f, 4f)
            curveTo(9.79f, 4f, 8f, 5.79f, 8f, 8f)
            curveTo(8f, 10.21f, 9.79f, 12f, 12f, 12f)
            close()
            moveTo(12f, 14f)
            curveTo(9.33f, 14f, 4f, 15.34f, 4f, 18f)
            lineTo(4f, 20f)
            lineTo(20f, 20f)
            lineTo(20f, 18f)
            curveTo(20f, 15.34f, 14.67f, 14f, 12f, 14f)
            close()
        }
    }

    val PersonOutlined: ImageVector by lazy {
        icon("PersonOutlined") {
            moveTo(12f, 6f)
            curveTo(13.1f, 6f, 14f, 6.9f, 14f, 8f)
            curveTo(14f, 9.1f, 13.1f, 10f, 12f, 10f)
            curveTo(10.9f, 10f, 10f, 9.1f, 10f, 8f)
            curveTo(10f, 6.9f, 10.9f, 6f, 12f, 6f)
            close()
            moveTo(12f, 16f)
            curveTo(14.7f, 16f, 17.8f, 17.29f, 18f, 18f)
            lineTo(6f, 18f)
            curveTo(6.23f, 17.28f, 9.31f, 16f, 12f, 16f)
            close()
            moveTo(12f, 4f)
            curveTo(9.79f, 4f, 8f, 5.79f, 8f, 8f)
            curveTo(8f, 10.21f, 9.79f, 12f, 12f, 12f)
            curveTo(14.21f, 12f, 16f, 10.21f, 16f, 8f)
            curveTo(16f, 5.79f, 14.21f, 4f, 12f, 4f)
            close()
            moveTo(12f, 14f)
            curveTo(9.33f, 14f, 4f, 15.34f, 4f, 18f)
            lineTo(4f, 20f)
            lineTo(20f, 20f)
            lineTo(20f, 18f)
            curveTo(20f, 15.34f, 14.67f, 14f, 12f, 14f)
            close()
        }
    }

    val Search: ImageVector by lazy {
        icon("Search") {
            moveTo(15.5f, 14f)
            lineTo(14.71f, 14f)
            lineTo(14.43f, 13.73f)
            curveTo(15.41f, 12.59f, 16f, 11.11f, 16f, 9.5f)
            curveTo(16f, 5.91f, 13.09f, 3f, 9.5f, 3f)
            curveTo(5.91f, 3f, 3f, 5.91f, 3f, 9.5f)
            curveTo(3f, 13.09f, 5.91f, 16f, 9.5f, 16f)
            curveTo(11.11f, 16f, 12.59f, 15.41f, 13.73f, 14.43f)
            lineTo(14f, 14.71f)
            lineTo(14f, 15.5f)
            lineTo(19f, 20.49f)
            lineTo(20.49f, 19f)
            lineTo(15.5f, 14f)
            close()
            moveTo(9.5f, 14f)
            curveTo(7.01f, 14f, 5f, 11.99f, 5f, 9.5f)
            curveTo(5f, 7.01f, 7.01f, 5f, 9.5f, 5f)
            curveTo(11.99f, 5f, 14f, 7.01f, 14f, 9.5f)
            curveTo(14f, 11.99f, 11.99f, 14f, 9.5f, 14f)
            close()
        }
    }

    val Add: ImageVector by lazy {
        icon("Add") {
            moveTo(19f, 13f)
            lineTo(13f, 13f)
            lineTo(13f, 19f)
            lineTo(11f, 19f)
            lineTo(11f, 13f)
            lineTo(5f, 13f)
            lineTo(5f, 11f)
            lineTo(11f, 11f)
            lineTo(11f, 5f)
            lineTo(13f, 5f)
            lineTo(13f, 11f)
            lineTo(19f, 11f)
            close()
        }
    }

    val HeartFilled: ImageVector by lazy {
        icon("HeartFilled") {
            moveTo(12f, 21.35f)
            lineTo(10.55f, 20.03f)
            curveTo(5.4f, 15.36f, 2f, 12.28f, 2f, 8.5f)
            curveTo(2f, 5.42f, 4.42f, 3f, 7.5f, 3f)
            curveTo(9.24f, 3f, 10.91f, 3.81f, 12f, 5.09f)
            curveTo(13.09f, 3.81f, 14.76f, 3f, 16.5f, 3f)
            curveTo(19.58f, 3f, 22f, 5.42f, 22f, 8.5f)
            curveTo(22f, 12.28f, 18.6f, 15.36f, 13.45f, 20.04f)
            lineTo(12f, 21.35f)
            close()
        }
    }

    val HeartOutlined: ImageVector by lazy {
        icon("HeartOutlined") {
            moveTo(16.5f, 3f)
            curveTo(14.76f, 3f, 13.09f, 3.81f, 12f, 5.09f)
            curveTo(10.91f, 3.81f, 9.24f, 3f, 7.5f, 3f)
            curveTo(4.42f, 3f, 2f, 5.42f, 2f, 8.5f)
            curveTo(2f, 12.28f, 5.4f, 15.36f, 10.55f, 20.04f)
            lineTo(12f, 21.35f)
            lineTo(13.45f, 20.03f)
            curveTo(18.6f, 15.36f, 22f, 12.28f, 22f, 8.5f)
            curveTo(22f, 5.42f, 19.58f, 3f, 16.5f, 3f)
            close()
            moveTo(12.1f, 18.55f)
            lineTo(12f, 18.65f)
            lineTo(11.9f, 18.55f)
            curveTo(7.14f, 14.24f, 4f, 11.39f, 4f, 8.5f)
            curveTo(4f, 6.5f, 5.5f, 5f, 7.5f, 5f)
            curveTo(9.04f, 5f, 10.54f, 5.99f, 11.07f, 7.36f)
            lineTo(12.94f, 7.36f)
            curveTo(13.46f, 5.99f, 14.96f, 5f, 16.5f, 5f)
            curveTo(18.5f, 5f, 20f, 6.5f, 20f, 8.5f)
            curveTo(20f, 11.39f, 16.86f, 14.24f, 12.1f, 18.55f)
            close()
        }
    }

    val Comment: ImageVector by lazy {
        icon("Comment") {
            moveTo(20f, 2f)
            lineTo(4f, 2f)
            curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f)
            lineTo(2f, 16f)
            curveTo(2f, 17.1f, 2.9f, 18f, 4f, 18f)
            lineTo(18f, 18f)
            lineTo(22f, 22f)
            lineTo(22f, 4f)
            curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f)
            close()
            moveTo(20f, 17.17f)
            lineTo(18.83f, 16f)
            lineTo(4f, 16f)
            lineTo(4f, 4f)
            lineTo(20f, 4f)
            lineTo(20f, 17.17f)
            close()
            moveTo(6f, 12f)
            lineTo(14f, 12f)
            lineTo(14f, 14f)
            lineTo(6f, 14f)
            close()
            moveTo(6f, 8f)
            lineTo(18f, 8f)
            lineTo(18f, 10f)
            lineTo(6f, 10f)
            close()
        }
    }

    val MoreHoriz: ImageVector by lazy {
        icon("MoreHoriz") {
            moveTo(6f, 10f)
            curveTo(4.9f, 10f, 4f, 10.9f, 4f, 12f)
            curveTo(4f, 13.1f, 4.9f, 14f, 6f, 14f)
            curveTo(7.1f, 14f, 8f, 13.1f, 8f, 12f)
            curveTo(8f, 10.9f, 7.1f, 10f, 6f, 10f)
            close()
            moveTo(18f, 10f)
            curveTo(16.9f, 10f, 16f, 10.9f, 16f, 12f)
            curveTo(16f, 13.1f, 16.9f, 14f, 18f, 14f)
            curveTo(19.1f, 14f, 20f, 13.1f, 20f, 12f)
            curveTo(20f, 10.9f, 19.1f, 10f, 18f, 10f)
            close()
            moveTo(12f, 10f)
            curveTo(10.9f, 10f, 10f, 10.9f, 10f, 12f)
            curveTo(10f, 13.1f, 10.9f, 14f, 12f, 14f)
            curveTo(13.1f, 14f, 14f, 13.1f, 14f, 12f)
            curveTo(14f, 10.9f, 13.1f, 10f, 12f, 10f)
            close()
        }
    }

    val ArrowBack: ImageVector by lazy {
        icon("ArrowBack") {
            moveTo(20f, 11f)
            lineTo(7.83f, 11f)
            lineTo(13.42f, 5.41f)
            lineTo(12f, 4f)
            lineTo(4f, 12f)
            lineTo(12f, 20f)
            lineTo(13.41f, 18.59f)
            lineTo(7.83f, 13f)
            lineTo(20f, 13f)
            close()
        }
    }

    val Send: ImageVector by lazy {
        icon("Send") {
            moveTo(2.01f, 21f)
            lineTo(23f, 12f)
            lineTo(2.01f, 3f)
            lineTo(2f, 10f)
            lineTo(17f, 12f)
            lineTo(2f, 14f)
            close()
        }
    }

    val Mic: ImageVector by lazy {
        icon("Mic") {
            moveTo(12f, 14f)
            curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
            lineTo(15f, 5f)
            curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
            curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
            lineTo(9f, 11f)
            curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
            close()
            moveTo(17.3f, 11f)
            curveTo(17.3f, 14f, 14.76f, 16.1f, 12f, 16.1f)
            curveTo(9.24f, 16.1f, 6.7f, 14f, 6.7f, 11f)
            lineTo(5f, 11f)
            curveTo(5f, 14.41f, 7.72f, 17.23f, 11f, 17.72f)
            lineTo(11f, 21f)
            lineTo(13f, 21f)
            lineTo(13f, 17.72f)
            curveTo(16.28f, 17.23f, 19f, 14.41f, 19f, 11f)
            lineTo(17.3f, 11f)
            close()
        }
    }

    val Image: ImageVector by lazy {
        icon("Image") {
            moveTo(21f, 19f)
            lineTo(21f, 5f)
            curveTo(21f, 3.9f, 20.1f, 3f, 19f, 3f)
            lineTo(5f, 3f)
            curveTo(3.9f, 3f, 3f, 3.9f, 3f, 5f)
            lineTo(3f, 19f)
            curveTo(3f, 20.1f, 3.9f, 21f, 5f, 21f)
            lineTo(19f, 21f)
            curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f)
            close()
            moveTo(8.5f, 13.5f)
            lineTo(11f, 16.51f)
            lineTo(14.5f, 12f)
            lineTo(19f, 18f)
            lineTo(5f, 18f)
            lineTo(8.5f, 13.5f)
            close()
        }
    }

    val Play: ImageVector by lazy {
        icon("Play") {
            moveTo(8f, 5f)
            lineTo(8f, 19f)
            lineTo(19f, 12f)
            close()
        }
    }

    val Shield: ImageVector by lazy {
        icon("Shield") {
            moveTo(12f, 1f)
            lineTo(3f, 5f)
            lineTo(3f, 11f)
            curveTo(3f, 16.55f, 6.84f, 21.74f, 12f, 23f)
            curveTo(17.16f, 21.74f, 21f, 16.55f, 21f, 11f)
            lineTo(21f, 5f)
            lineTo(12f, 1f)
            close()
            moveTo(12f, 11.99f)
            lineTo(19f, 11.99f)
            curveTo(18.47f, 16.11f, 15.72f, 19.78f, 12f, 20.93f)
            lineTo(12f, 12f)
            lineTo(5f, 12f)
            lineTo(5f, 6.3f)
            lineTo(12f, 3.19f)
            lineTo(12f, 11.99f)
            close()
        }
    }

    val Pin: ImageVector by lazy {
        icon("Pin") {
            moveTo(16f, 12f)
            lineTo(16f, 4f)
            lineTo(17f, 4f)
            lineTo(17f, 2f)
            lineTo(7f, 2f)
            lineTo(7f, 4f)
            lineTo(8f, 4f)
            lineTo(8f, 12f)
            lineTo(6f, 14f)
            lineTo(6f, 16f)
            lineTo(11f, 16f)
            lineTo(11f, 22f)
            lineTo(13f, 22f)
            lineTo(13f, 16f)
            lineTo(18f, 16f)
            lineTo(18f, 14f)
            close()
        }
    }

    val Camera: ImageVector by lazy {
        icon("Camera") {
            moveTo(9f, 2f)
            lineTo(7.17f, 4f)
            lineTo(4f, 4f)
            curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f)
            lineTo(2f, 18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
            lineTo(20f, 20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            lineTo(22f, 6f)
            curveTo(22f, 4.9f, 21.1f, 4f, 20f, 4f)
            lineTo(16.83f, 4f)
            lineTo(15f, 2f)
            close()
            moveTo(12f, 7f)
            curveTo(14.76f, 7f, 17f, 9.24f, 17f, 12f)
            curveTo(17f, 14.76f, 14.76f, 17f, 12f, 17f)
            curveTo(9.24f, 17f, 7f, 14.76f, 7f, 12f)
            curveTo(7f, 9.24f, 9.24f, 7f, 12f, 7f)
            close()
            moveTo(12f, 9f)
            curveTo(10.34f, 9f, 9f, 10.34f, 9f, 12f)
            curveTo(9f, 13.66f, 10.34f, 15f, 12f, 15f)
            curveTo(13.66f, 15f, 15f, 13.66f, 15f, 12f)
            curveTo(15f, 10.34f, 13.66f, 9f, 12f, 9f)
            close()
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            moveTo(19f, 6.41f)
            lineTo(17.59f, 5f)
            lineTo(12f, 10.59f)
            lineTo(6.41f, 5f)
            lineTo(5f, 6.41f)
            lineTo(10.59f, 12f)
            lineTo(5f, 17.59f)
            lineTo(6.41f, 19f)
            lineTo(12f, 13.41f)
            lineTo(17.59f, 19f)
            lineTo(19f, 17.59f)
            lineTo(13.41f, 12f)
            close()
        }
    }

    private fun icon(
        name: String,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = "KnotIcons.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.EvenOdd,
            pathBuilder = block,
        )
    }.build()
}
