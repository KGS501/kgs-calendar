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
    return ImageVector.Builder("KgsWordmark", 5386.dp, 522.dp, 5386f, 522f).apply {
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

/**
 * CALENDAR in the outlines of Bungee, the typeface of the KGS Notes logo (SIL Open Font License 1.1), with thinner
 * strokes, so that it does not outweigh KGS: the points moved, and sharp corners stayed sharp.
 */
private const val CalendarLetters =
    "M455 720H236Q115 720 57.5 670Q0 620 0 516V205Q0 100 57.5 50Q115 0 236 0H455Q491 0 491 36V140Q491 176 455 176H264Q193 176 193 234V490Q193 546 264 546H455Q491 546 491 582V684Q491 720 455 720ZM774 684Q774 720 738 720H625Q589 720 589 684V420Q589 390 598.5 351Q608 312 628 260L715 33Q726 0 766 0H1000Q1039 0 1050 33L1137 260Q1157 312 1166.5 351Q1176 390 1176 420V684Q1176 720 1140 720H1025Q986 720 986 684V537H774ZM838 193 781 372H984L927 193Q920 176 908 176H857Q845 176 838 193ZM1804 720H1335Q1299 720 1299 684V36Q1299 0 1335 0H1455Q1491 0 1491 36V547H1656V374Q1656 338 1692 338H1804Q1840 338 1840 374V684Q1840 720 1804 720ZM2419 720H1990Q1954 720 1954 684V36Q1954 0 1990 0H2419Q2455 0 2455 36V136Q2455 172 2419 172H2144V275H2338Q2374 275 2374 311V401Q2374 437 2338 437H2144V548H2419Q2455 548 2455 584V684Q2455 720 2419 720ZM2725 720H2609Q2573 720 2573 684V36Q2573 0 2609 0H2685Q2720 0 2743 27L2965 283V36Q2965 0 3001 0H3117Q3153 0 3153 36V684Q3153 720 3117 720H3001Q2965 720 2965 684V540L2761 305V684Q2761 720 2725 720ZM3629 720H3327Q3291 720 3291 684V36Q3291 0 3327 0H3629Q3755 0 3815 50Q3875 100 3875 204V516Q3875 620 3815 670Q3755 720 3629 720ZM3483 174V546H3624Q3684 546 3684 488V232Q3684 174 3624 174ZM4172 684Q4172 720 4136 720H4023Q3987 720 3987 684V420Q3987 390 3996.5 351Q4006 312 4026 260L4113 33Q4124 0 4164 0H4398Q4437 0 4448 33L4535 260Q4555 312 4564.5 351Q4574 390 4574 420V684Q4574 720 4538 720H4423Q4384 720 4384 684V537H4172ZM4236 193 4179 372H4382L4325 193Q4318 176 4306 176H4255Q4243 176 4236 193ZM4852 720H4733Q4697 720 4697 684V36Q4697 0 4733 0H5031Q5106 0 5149 21Q5192 42 5210 79.5Q5228 117 5228 167V213Q5228 255 5216 284Q5204 313 5172 327Q5227 333 5260 371Q5293 409 5293 472V684Q5293 720 5257 720H5137Q5101 720 5101 684V531Q5101 503 5091 492Q5081 481 5056 481H4888V684Q4888 720 4852 720ZM4888 163V317H4990Q5020 317 5031 303.5Q5042 290 5042 266V214Q5042 190 5031 176.5Q5020 163 4990 163Z"
