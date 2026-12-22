package com.possatstack.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.possatstack.app.ui.theme.PosInfo
import com.possatstack.app.ui.theme.PosInfoContainer
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosLine
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.ui.theme.PosNeutralContainer
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.ui.theme.PosSuccessContainer
import com.possatstack.app.ui.theme.PosWarning
import com.possatstack.app.ui.theme.PosWarningContainer

@Composable
fun SecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = PosInk,
    borderColor: Color = PosLine,
) {
    OutlinedButton(
        onClick = onClick,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = contentColor),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(32.dp),
        modifier = modifier.fillMaxWidth().height(52.dp),
    ) {
        Text(text = label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun PosCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = Color.White,
        contentColor = PosInk,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, PosLine),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(content = content)
    }
}

@Composable
fun KeyValueRow(
    label: String,
    value: String,
    valueColor: Color = PosInk,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text = label, fontSize = 14.sp, color = PosMuted)
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = PosMuted,
        modifier = modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

enum class TagTone { NEUTRAL, SUCCESS, WARNING }

@Composable
fun StatusTag(
    text: String,
    tone: TagTone,
) {
    val (content, container) =
        when (tone) {
            TagTone.NEUTRAL -> PosMuted to PosNeutralContainer
            TagTone.SUCCESS -> PosSuccess to PosSuccessContainer
            TagTone.WARNING -> PosWarning to PosWarningContainer
        }
    Text(
        text = text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = content,
        maxLines = 1,
        modifier =
            Modifier
                .background(container, RoundedCornerShape(20.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
fun InfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    isWarning: Boolean = false,
) {
    Text(
        text = text,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = if (isWarning) PosWarning else PosInfo,
        modifier =
            modifier
                .fillMaxWidth()
                .background(if (isWarning) PosWarningContainer else PosInfoContainer, RoundedCornerShape(12.dp))
                .padding(14.dp),
    )
}

@Composable
fun MessageState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier.size(88.dp).background(PosNeutralContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = PosInk, modifier = Modifier.size(44.dp))
        }
        Text(
            text = title,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = PosInk,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = PosMuted,
            textAlign = TextAlign.Center,
        )
    }
}
