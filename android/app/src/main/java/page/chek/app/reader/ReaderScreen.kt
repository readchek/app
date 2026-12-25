package page.chek.app.reader

import androidx.compose.runtime.Composable
import page.chek.app.ui.components.Placeholder

@Composable
fun ReaderScreen(item: ReadingItem, onClose: () -> Unit) = Placeholder(item.title)
