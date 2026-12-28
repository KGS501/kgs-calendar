package com.kgs.calendar.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import com.kgs.calendar.ui.res.Res
import com.kgs.calendar.ui.res.stringResource

/**
 * The app's name on one line as its logo: a K of the app icon's bar and day tiles, G and S to go with it, and
 * CALENDAR in the color of text ([WarmInk]). Give it a width or a height; the other follows.
 */
@Composable
internal fun KgsWordmark(modifier: Modifier = Modifier) {
    val ink = WarmInk
    val mark = remember(ink) { wordmark(ink) }
    Image(
        painter = rememberVectorPainter(mark),
        contentDescription = stringResource(Res.string.app_name),
        modifier = modifier.aspectRatio(mark.viewportWidth / mark.viewportHeight),
    )
}

private fun wordmark(ink: Color): ImageVector {
    val blue = SolidColor(Color(0xFF2F5AEA))
    fun nodes(path: String) = PathParser().parsePathString(path).toNodes()
    return ImageVector.Builder("KgsWordmark", 5593.dp, 522.dp, 5593f, 522f).apply {
        addPath(nodes(LetterK), fill = blue)
        group(translationX = 577.6f) { addPath(nodes(LetterG), fill = blue) }
        group(translationX = 1015.6f) { addPath(nodes(LetterS), fill = blue) }
        group(scaleX = 0.725f, scaleY = 0.725f, translationX = 1549f) { addPath(nodes(CalendarLetters), fill = SolidColor(ink)) }
    }.build()
}

/** The bar and the day tiles inside the calendar of the app's icon. */
private const val LetterK =
    "M32.6,0h77.8a32.6,32.6 0,0 1,32.6 32.6v456.8a32.6,32.6 0,0 1,-32.6 32.6h-77.8a32.6,32.6 0,0 1,-32.6 -32.6v-456.8a32.6,32.6 0,0 1,32.6 -32.6zM216.7,183.5h89.2a32.6,32.6 0,0 1,32.6 32.6v89.2a32.6,32.6 0,0 1,-32.6 32.6h-89.2a32.6,32.6 0,0 1,-32.6 -32.6v-89.2a32.6,32.6 0,0 1,32.6 -32.6zM395.8,0h89.2a32.6,32.6 0,0 1,32.6 32.6v89.2a32.6,32.6 0,0 1,-32.6 32.6h-89.2a32.6,32.6 0,0 1,-32.6 -32.6v-89.2a32.6,32.6 0,0 1,32.6 -32.6zM395.8,367.6h89.2a32.6,32.6 0,0 1,32.6 32.6v89.2a32.6,32.6 0,0 1,-32.6 32.6h-89.2a32.6,32.6 0,0 1,-32.6 -32.6v-89.2a32.6,32.6 0,0 1,32.6 -32.6z"

/** Drawn for this name, after the ones of KGS Notes: 80 % of the K's stroke, which looks as heavy beside its open tiles. */
private const val LetterG =
    "M0 112A112 112 0 0 1 112 0L340.6 0A25.4 25.4 0 0 1 366 25.4L366 89A25.4 25.4 0 0 1 340.6 114.4L144.4 114.4A30 30 0 0 0 114.4 144.4L114.4 377.6A30 30 0 0 0 144.4 407.6L235.6 407.6A30 30 0 0 0 265.6 377.6L265.6 318.2L223 318.2A25.4 25.4 0 0 1 197.6 292.8L197.6 229.2A25.4 25.4 0 0 1 223 203.8L332 203.8A48 48 0 0 1 380 251.8L380 410A112 112 0 0 1 268 522L112 522A112 112 0 0 1 0 410Z"
private const val LetterS =
    "M331.7 25.4A25.4 25.4 0 0 0 306.3 0L112 0A112 112 0 0 0 0 112L0 206.2A112 112 0 0 0 112 318.2L199.3 318.2A30 30 0 0 1 229.3 348.2L229.3 377.6A30 30 0 0 1 199.3 407.6L35.4 407.6A25.4 25.4 0 0 0 10 433L10 496.6A25.4 25.4 0 0 0 35.4 522L231.7 522A112 112 0 0 0 343.7 410L343.7 315.8A112 112 0 0 0 231.7 203.8L144.4 203.8A30 30 0 0 1 114.4 173.8L114.4 144.4A30 30 0 0 1 144.4 114.4L306.3 114.4A25.4 25.4 0 0 0 331.7 89Z"

/** CALENDAR in Bungee, the typeface of the KGS Notes logo (SIL Open Font License 1.1), as outlines. */
private const val CalendarLetters =
    "M490 720H246Q120 720 60 670Q0 620 0 516V205Q0 100 60 50Q120 0 246 0H490Q526 0 526 36V157Q526 193 490 193H289Q228 193 228 243V481Q228 529 289 529H490Q526 529 526 565V684Q526 720 490 720ZM843 684Q843 720 807 720H660Q624 720 624 684V420Q624 390 633.5 351Q643 312 663 260L750 33Q761 0 801 0H1070Q1109 0 1120 33L1207 260Q1227 312 1236.5 351Q1246 390 1246 420V684Q1246 720 1210 720H1059Q1020 720 1020 684V544H843ZM900 210 853 362H1010L963 210Q956 193 944 193H919Q907 193 900 210ZM1914 720H1405Q1369 720 1369 684V36Q1369 0 1405 0H1560Q1596 0 1596 36V531H1733V369Q1733 333 1769 333H1914Q1950 333 1950 369V684Q1950 720 1914 720ZM2564 720H2100Q2064 720 2064 684V36Q2064 0 2100 0H2564Q2600 0 2600 36V153Q2600 189 2564 189H2288V266H2483Q2519 266 2519 302V409Q2519 445 2483 445H2288V531H2564Q2600 531 2600 567V684Q2600 720 2564 720ZM2904 720H2754Q2718 720 2718 684V36Q2718 0 2754 0H2858Q2894 0 2917 27L3111 249V36Q3111 0 3147 0H3297Q3333 0 3333 36V684Q3333 720 3297 720H3147Q3111 720 3111 684V561L2940 354V684Q2940 720 2904 720ZM3844 720H3507Q3471 720 3471 684V36Q3471 0 3507 0H3844Q3970 0 4030 50Q4090 100 4090 204V516Q4090 620 4030 670Q3970 720 3844 720ZM3698 191V531H3817Q3864 531 3864 482V239Q3864 191 3817 191ZM4421 684Q4421 720 4385 720H4238Q4202 720 4202 684V420Q4202 390 4211.5 351Q4221 312 4241 260L4328 33Q4339 0 4379 0H4648Q4687 0 4698 33L4785 260Q4805 312 4814.5 351Q4824 390 4824 420V684Q4824 720 4788 720H4637Q4598 720 4598 684V544H4421ZM4478 210 4431 362H4588L4541 210Q4534 193 4522 193H4497Q4485 193 4478 210ZM5137 720H4983Q4947 720 4947 684V36Q4947 0 4983 0H5316Q5391 0 5434 21Q5477 42 5495 79.5Q5513 117 5513 167V213Q5513 255 5501 284Q5489 313 5457 327Q5512 333 5545 371Q5578 409 5578 472V684Q5578 720 5542 720H5387Q5351 720 5351 684V531Q5351 508 5342.5 498Q5334 488 5313 488H5173V684Q5173 720 5137 720ZM5173 180V308H5248Q5274 308 5283 294.5Q5292 281 5292 261V227Q5292 207 5283 193.5Q5274 180 5248 180Z"
