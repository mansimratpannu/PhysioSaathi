package com.physiosaathi.ui.components

import com.physiosaathi.ui.theme.LocalPanelTone
import androidx.compose.foundation.layout.RowScope
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.physiosaathi.R
import com.physiosaathi.ui.theme.LocalCardShadow
import com.physiosaathi.ui.theme.PanelTheme
import com.physiosaathi.ui.theme.PanelTone

/*
 * The pieces every screen is built from. DESIGN.md says when to use which.
 *
 * A screen that needs something slightly different should change the piece here, or do
 * without, rather than draw its own: that is how forty screens stay one app.
 */

/** A card: white by default, or one of the tints. With [onClick], all of it is the button. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    tone: PanelTone = PanelTone.WHITE,
    onClick: (() -> Unit)? = null,
    /** The one that is chosen, in a list to choose from. An outline, not only a colour. */
    outlined: Boolean = false,
    padding: Dp = if (tone == PanelTone.DEEP) 20.dp else 16.dp,
    spacing: Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val edge = when {
        outlined -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        tone == PanelTone.WHITE && !LocalCardShadow.current -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        else -> null
    }
    val pressed = if (onClick != null) Modifier.pressedScale(source) else Modifier
    val raised = if (tone == PanelTone.WHITE || tone == PanelTone.DEEP) Modifier.softShadow(MaterialTheme.shapes.medium) else Modifier
    PanelTheme(tone) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .then(pressed)
                .then(raised)
                .clip(MaterialTheme.shapes.medium)
                .then(
                    if (onClick != null) Modifier.clickable(source, ripple(), role = Role.Button, onClick = onClick)
                    else Modifier,
                ),
            colors = CardDefaults.cardColors(
                containerColor = tone.container,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = edge,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(padding),
                verticalArrangement = Arrangement.spacedBy(spacing),
                content = content,
            )
        }
    }
}

/** What lifts a card off the page: wide, faint and green, so that it reads as light and not as a line. */
@Composable
fun Modifier.softShadow(shape: Shape): Modifier =
    if (LocalCardShadow.current) dropShadow(shape, CardShadow) else this

private val CardShadow = Shadow(radius = 24.dp, color = Color(0xFF0E3B34), offset = DpOffset(0.dp, 8.dp), alpha = 0.07f)

/** An icon in a soft circle, at the start of most list rows. Says nothing aloud by itself. */
@Composable
fun IconBadge(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tone: PanelTone = PanelTone.SAGE,
    size: Dp = 44.dp,
    container: Color = tone.container,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier.size(size).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/**
 * The patient's initial in a circle, where the design has a photograph.
 *
 * This app stores no images, deliberately: a photograph of a patient is health data the moment
 * it sits beside their condition. A letter carries the same "this is you" without any of that.
 */
@Composable
fun InitialBadge(name: String, size: Dp, modifier: Modifier = Modifier) {
    val letter = name.trim().firstOrNull()?.uppercase()
    Box(
        modifier.size(size).clip(CircleShape).background(PanelTone.SAGE.container),
        contentAlignment = Alignment.Center,
    ) {
        if (letter == null) {
            Icon(
                painterResource(R.drawable.ic_profile),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(size * 0.5f),
            )
        } else {
            Text(
                letter,
                style = if (size >= 72.dp) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** A round white button with an icon in it: back, edit, search, notifications. */
@Composable
fun CircleIconButton(
    @DrawableRes icon: Int,
    /** What a screen reader says. Required: there are no words on the button itself. */
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.size(48.dp).semantics { role = Role.Button },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(24.dp))
        }
    }
}

/** A heading between cards, with room for a short fact on the right. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(
        modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (trailing != null) {
            Text(
                trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** A row that opens something: badge, words, chevron. Goes inside a [Panel] with no padding. */
@Composable
fun MenuRow(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    tone: PanelTone = PanelTone.SAGE,
    danger: Boolean = false,
    /** Only a row that opens a page has the arrow. One that ends in a question has none. */
    opens: Boolean = !danger,
) {
    val ink = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val mark = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 68.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconBadge(icon, tone = tone, tint = mark)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = ink)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (opens) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** One of a few things to pick. Ink when it is picked. */
@Composable
fun ChoicePill(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = CircleShape,
        color = animateColorAsState(
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
            fadeSpec(),
            label = "choice",
        ).value,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.semantics { role = Role.Checkbox },
    ) {
        Box(
            Modifier.heightIn(min = 44.dp).padding(horizontal = 18.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { label() }
        }
    }
}

/** Two or three views of the same thing in one white pill, with the ink sliding to the chosen one. */
@Composable
fun <T> SegmentedPills(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(4.dp)
            .slidingPill(options.indexOf(selected), options.size, MaterialTheme.colorScheme.primary),
    ) {
        options.forEach { option ->
            val on = option == selected
            Surface(
                selected = on,
                onClick = { onSelect(option) },
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = animateColorAsState(
                    if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    fadeSpec(),
                    label = "segment",
                ).value,
                modifier = Modifier.weight(1f).semantics { role = Role.Tab },
            ) {
                Box(
                    Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label(option), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** How much of something is done. Grows to its value; says nothing aloud, so put the figure beside it. */
@Composable
fun ProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    track: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
) {
    val filled = growTo(fraction.coerceIn(0f, 1f))
    Box(
        modifier.fillMaxWidth().height(8.dp).drawBehind {
            val round = CornerRadius(size.height / 2f)
            drawRoundRect(track, cornerRadius = round)
            val width = size.width * filled.value
            if (width > 0f) drawRoundRect(color, size = Size(width.coerceAtLeast(size.height), size.height), cornerRadius = round)
        },
    )
}

/** Where somebody is in a few steps. Silent: the words beside it say "Step 2 of 7". */
@Composable
fun PagerDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { i ->
            val width by animateDpAsState(if (i == current) 24.dp else 8.dp, moveSpec(), label = "dot")
            Box(
                Modifier
                    .size(width = width, height = 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (i == current) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    ),
            )
        }
    }
}

/**
 * Where somebody types: a white pill with its label inside.
 *
 * The label floats up rather than being a placeholder. A placeholder disappears with the first
 * letter, which leaves a filled-in form with nothing saying which box is which, on screen or to
 * a screen reader. The outline is there because a white box on a white card has no edge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhysioField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = false,
    minLines: Int = 1,
    textStyle: TextStyle = LocalTextStyle.current,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // A tall box with fully round ends loses its corners' worth of text, so only one line gets them.
    val shape = if (singleLine) CircleShape else RoundedCornerShape(24.dp)
    val edge = when {
        isError -> MaterialTheme.colorScheme.error
        focused -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    val fill = MaterialTheme.colorScheme.surfaceContainer
    val colors = TextFieldDefaults.colors(
        focusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val checkThis = stringResource(R.string.field_error_spoken)
    // Next goes to the box below. Left alone it stops at a button inside this one, such as Show.
    val focus = LocalFocusManager.current
    val actions = if (trailingIcon == null || keyboardActions.onNext != null) {
        keyboardActions
    } else {
        KeyboardActions(
            onDone = keyboardActions.onDone,
            onGo = keyboardActions.onGo,
            onNext = { focus.moveFocus(FocusDirection.Down) },
            onPrevious = keyboardActions.onPrevious,
            onSearch = keyboardActions.onSearch,
            onSend = keyboardActions.onSend,
        )
    }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .then(if (isError) Modifier.semantics { error(checkThis) } else Modifier)
            .defaultMinSize(minWidth = 96.dp, minHeight = 60.dp),
        singleLine = singleLine,
        minLines = minLines,
        textStyle = MaterialTheme.typography.bodyLarge.merge(textStyle).copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = actions,
        interactionSource = source,
    ) { inner ->
        TextFieldDefaults.DecorationBox(
            value = value,
            innerTextField = inner,
            enabled = true,
            singleLine = singleLine,
            visualTransformation = visualTransformation,
            interactionSource = source,
            isError = isError,
            label = label,
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            suffix = suffix,
            supportingText = supportingText,
            colors = colors,
            contentPadding = TextFieldDefaults.contentPaddingWithLabel(
                start = if (leadingIcon == null) 22.dp else 12.dp,
                end = if (trailingIcon == null) 22.dp else 12.dp,
            ),
            container = {
                Box(
                    Modifier
                        .background(fill, shape)
                        .border(if (focused || isError) 2.dp else 1.dp, edge, shape),
                )
            },
        )
    }
}

/**
 * Every button that is not the main one on its screen: a soft fill and strong words.
 *
 * An outline round grey words looked switched off. On a sage or sand card, where the usual fill
 * would sink into the card, it turns white by itself.
 */
@Composable
fun QuietButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val onTint = LocalPanelTone.current == PanelTone.SAGE || LocalPanelTone.current == PanelTone.SAND
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (onTint) colors.surfaceContainer else colors.primaryContainer,
            contentColor = if (onTint) colors.onSurface else colors.onPrimaryContainer,
        ),
        content = content,
    )
}

/** Something is stopping the app from helping, and this button puts it right. */
@Composable
fun WarningCard(text: String, action: String, onAction: () -> Unit) {
    Panel(tone = PanelTone.SAND, spacing = 12.dp) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        QuietButton(onAction, Modifier.fillMaxWidth()) { Text(action, textAlign = TextAlign.Center) }
    }
}
