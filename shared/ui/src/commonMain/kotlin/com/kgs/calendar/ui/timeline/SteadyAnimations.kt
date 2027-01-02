package com.kgs.calendar.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp

/*
 * animateFloatAsState and animateDpAsState for parts of the timeline that recompose in every frame of
 * a swipe or a morph. Those start work on every recomposition, even when nothing about them changes,
 * which took a quarter of the time of a frame with a few dozen cards. These only do when the target
 * changes; otherwise they behave the same.
 */

@Composable
internal fun steadyFloatAsState(targetValue: Float, animationSpec: AnimationSpec<Float>, label: String): State<Float> =
    steadyValueAsState(targetValue, Float.VectorConverter, animationSpec, label)

@Composable
internal fun steadyDpAsState(targetValue: Dp, animationSpec: AnimationSpec<Dp>, label: String): State<Dp> =
    steadyValueAsState(targetValue, Dp.VectorConverter, animationSpec, label)

@Composable
private fun <T> steadyValueAsState(
    targetValue: T,
    converter: TwoWayConverter<T, *>,
    animationSpec: AnimationSpec<T>,
    label: String,
): State<T> {
    val value = remember { SteadyValue(targetValue, converter, label) }
    if (value.first != targetValue) value.moves = true
    if (value.moves) LaunchedEffect(targetValue) { value.animatable.animateTo(targetValue, animationSpec) }
    return value.state
}

private class SteadyValue<T>(val first: T, converter: TwoWayConverter<T, *>, label: String) {
    @Suppress("UNCHECKED_CAST")
    val animatable = Animatable(first, converter as TwoWayConverter<T, androidx.compose.animation.core.AnimationVector1D>, null, label)
    val state: State<T> = animatable.asState()
    var moves = false
}
