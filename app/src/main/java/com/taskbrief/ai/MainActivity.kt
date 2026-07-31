package com.taskbrief.ai

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TaskBriefApp()
        }
    }
}

enum class OutputType(val label: String) {
    Brief("Короткий brief"),
    TechSpec("ТЗ для розробника"),
    Backlog("Список задач"),
    UserStories("User stories"),
    AcceptanceCriteria("Acceptance criteria"),
    Questions("Уточнюючі питання"),
    Consultation("Консультація")
}

enum class GenerationMode(val label: String) {
    Local("Сформувати локально"),
    Prompt("Промпт для ChatGPT")
}

data class DraftTask(
    val title: String,
    val input: String,
    val outputType: OutputType,
    val generationMode: GenerationMode,
    val photo: Bitmap?,
    val photoUri: Uri?,
    val result: String
)

@Composable
fun TaskBriefApp() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            val history = remember { mutableStateListOf<DraftTask>() }
            var screen by remember { mutableStateOf("create") }
            var selectedTask by remember { mutableStateOf<DraftTask?>(null) }

            when (screen) {
                "history" -> HistoryScreen(
                    history = history,
                    onOpen = {
                        selectedTask = it
                        screen = "result"
                    },
                    onCreate = {
                        selectedTask = null
                        screen = "create"
                    }
                )

                "result" -> ResultScreen(
                    task = selectedTask,
                    onBack = { screen = "create" },
                    onHistory = { screen = "history" }
                )

                else -> CreateTaskScreen(
                    onGenerated = {
                        history.add(0, it)
                        selectedTask = it
                        screen = "result"
                    },
                    onHistory = { screen = "history" }
                )
            }
        }
    }
}

@Composable
fun CreateTaskScreen(
    onGenerated: (DraftTask) -> Unit,
    onHistory: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(OutputType.TechSpec) }
    var generationMode by remember { mutableStateOf(GenerationMode.Prompt) }
    var isGenerating by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var latestPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var latestPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var photoCount by remember { mutableStateOf(0) }
    var latestOcrText by remember { mutableStateOf("") }
    val textRecognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        status = if (granted) {
            "Дозвіл на мікрофон надано. Натисни голос ще раз для диктування."
        } else {
            "Без дозволу на мікрофон голосовий ввід не працюватиме."
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val matches = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            .orEmpty()
        if (matches.isNotEmpty()) {
            input = listOf(input, matches.first())
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
        }
    }

    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { saved ->
        val uri = latestPhotoUri
        if (saved && uri != null) {
            val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }

            if (bitmap == null) {
                status = "Фото збережено, але не вдалося відкрити файл."
                return@rememberLauncherForActivityResult
            }

            latestPhoto = bitmap
            photoCount += 1
            status = "Фото додано. Розпізнаю текст із фото..."

            val image = InputImage.fromFilePath(context, uri)
            textRecognizer.process(image)
                .addOnSuccessListener { result ->
                    val recognizedText = result.text.trim()
                    latestOcrText = recognizedText

                    if (recognizedText.isBlank()) {
                        status = "Фото додано, але текст не розпізнано. Можна додати опис голосом або вручну."
                    } else {
                        input = listOf(
                            input,
                            "Текст із фото:\n$recognizedText"
                        )
                            .filter { it.isNotBlank() }
                            .joinToString("\n\n")
                        status = "Текст із фото розпізнано й додано до опису задачі."
                    }
                }
                .addOnFailureListener { error ->
                    status = "Не вдалося розпізнати текст із фото: ${error.message ?: "невідома помилка"}"
                }
        } else {
            status = "Фото не додано."
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val captureUri = createCapturePhotoUri(context)
            latestPhotoUri = captureUri
            photoLauncher.launch(captureUri)
        } else {
            status = "Без дозволу на камеру фото не працюватиме."
        }
    }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("TaskBrief AI", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = onHistory) { Text("Історія") }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Опиши задачу текстом, голосом або додай фото. MVP вже готує структуру майбутнього AI-flow.",
                style = MaterialTheme.typography.bodyMedium
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Назва задачі") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Сирий опис задачі") },
                minLines = 7,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Дозвіл на голос")
                }

                Button(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                            )
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uk-UA")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Опиши задачу")
                        }
                        speechLauncher.launch(intent)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Голос")
                }
            }

            OutlinedButton(
                onClick = {
                    val permission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    )
                    if (permission == PackageManager.PERMISSION_GRANTED) {
                        val captureUri = createCapturePhotoUri(context)
                        latestPhotoUri = captureUri
                        photoLauncher.launch(captureUri)
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Зробити фото")
            }

            latestPhoto?.let { bitmap ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Додано фото: $photoCount", fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(8.dp))
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "Останнє додане фото",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                        )
                        if (latestOcrText.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Розпізнаний текст:", fontWeight = FontWeight.SemiBold)
                            Text(latestOcrText, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            OutputTypeSelector(
                selectedType = selectedType,
                onSelect = { selectedType = it }
            )

            GenerationModeSelector(
                selectedMode = generationMode,
                onSelect = { generationMode = it }
            )

            Button(
                onClick = {
                    isGenerating = true
                    status = "Формую структурований текст..."
                    scope.launch {
                        val generated = when (generationMode) {
                            GenerationMode.Local -> LocalBriefGenerator.generate(
                                title = title.ifBlank { "Нова задача" },
                                input = input,
                                outputType = selectedType
                            )

                            GenerationMode.Prompt -> ChatGptPromptBuilder.build(
                                title = title.ifBlank { "Нова задача" },
                                input = input,
                                outputType = selectedType
                            )
                        }
                        isGenerating = false
                        status = ""
                        onGenerated(
                            DraftTask(
                                title = title.ifBlank { "Нова задача" },
                                input = input,
                                outputType = selectedType,
                                generationMode = generationMode,
                                photo = latestPhoto,
                                photoUri = latestPhotoUri,
                                result = generated
                            )
                        )
                    }
                },
                enabled = input.isNotBlank() && !isGenerating,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isGenerating) "Генерація..." else generationMode.label)
            }

            if (status.isNotBlank()) {
                Text(status, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun GenerationModeSelector(
    selectedMode: GenerationMode,
    onSelect: (GenerationMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Режим", fontWeight = FontWeight.SemiBold)
        GenerationMode.values().forEach { mode ->
            if (selectedMode == mode) {
                Button(
                    onClick = { onSelect(mode) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(mode.label)
                }
            } else {
                OutlinedButton(
                    onClick = { onSelect(mode) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(mode.label)
                }
            }
        }
        Text(
            "Без backend: підготує готовий промпт, який можна вставити в ChatGPT.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
fun OutputTypeSelector(
    selectedType: OutputType,
    onSelect: (OutputType) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Формат результату", fontWeight = FontWeight.SemiBold)
        OutputType.values().forEach { type ->
            val selected = selectedType == type
            if (selected) {
                Button(
                    onClick = { onSelect(type) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(type.label)
                }
            } else {
                OutlinedButton(
                    onClick = { onSelect(type) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(type.label)
                }
            }
        }
    }
}

@Composable
fun ResultScreen(
    task: DraftTask?,
    onBack: () -> Unit,
    onHistory: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val result = task?.result.orEmpty()

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(task?.title ?: "Результат", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onHistory) { Text("Історія") }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(task?.outputType?.label ?: "", fontWeight = FontWeight.SemiBold)
            Text(task?.generationMode?.label ?: "", style = MaterialTheme.typography.bodySmall)

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Text(
                    text = result.ifBlank { "Результат ще не сформовано." },
                    modifier = Modifier.padding(16.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { clipboard.setText(AnnotatedString(result)) },
                    enabled = result.isNotBlank()
                ) {
                    Text("Копіювати")
                }
                OutlinedButton(
                    onClick = {
                        shareText(context, result)
                    },
                    enabled = result.isNotBlank()
                ) {
                    Text("Текст")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        val photoUri = task?.photoUri
                        val photo = task?.photo
                        if (photoUri != null) {
                            sharePhotoUri(context, photoUri)
                        } else if (photo != null) {
                            sharePhoto(context, photo)
                        }
                    },
                    enabled = task?.photo != null || task?.photoUri != null
                ) {
                    Text("Фото")
                }

                OutlinedButton(
                    onClick = {
                        val photo = task?.photo
                        val photoUri = task?.photoUri
                        if (photoUri != null) {
                            shareTextAndPhotoUri(context, result, photoUri)
                        } else if (photo != null) {
                            shareTextAndPhoto(context, result, photo)
                        } else {
                            shareText(context, result)
                        }
                    },
                    enabled = result.isNotBlank()
                ) {
                    Text("Текст + фото")
                }
            }

            if (task?.photo != null || task?.photoUri != null) {
                Text(
                    "Якщо застосунок не прикріпив фото разом із текстом, спочатку надішліть фото, потім промпт.",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            OutlinedButton(onClick = onBack) { Text("Нова задача") }
        }
    }
}

@Composable
fun HistoryScreen(
    history: List<DraftTask>,
    onOpen: (DraftTask) -> Unit,
    onCreate: () -> Unit
) {
    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Історія", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onCreate) { Text("Нова") }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (history.isEmpty()) {
                Text("Поки немає збережених задач.")
            } else {
                history.forEach { task ->
                    Card(modifier = Modifier.clickable { onOpen(task) }) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(task.title, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(task.outputType.label, style = MaterialTheme.typography.bodySmall)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(task.input.take(120), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

object LocalBriefGenerator {
    fun generate(title: String, input: String, outputType: OutputType): String {
        return when (outputType) {
            OutputType.Brief -> brief(title, input)
            OutputType.TechSpec -> techSpec(title, input)
            OutputType.Backlog -> backlog(title, input)
            OutputType.UserStories -> userStories(title, input)
            OutputType.AcceptanceCriteria -> acceptanceCriteria(title, input)
            OutputType.Questions -> questions(title, input)
            OutputType.Consultation -> consultation(title, input)
        }
    }

    private fun brief(title: String, input: String) = """
        Назва: $title

        Короткий опис:
        $input

        Проблема:
        Потрібно уточнити, яку конкретну проблему користувача або бізнесу вирішує ця задача.

        Бажаний результат:
        Сформувати зрозумілий результат, який можна передати розробнику.

        Що уточнити:
        - Хто користувач?
        - Який головний сценарій?
        - Які дані треба зберігати?
        - Який результат вважається успіхом?
    """.trimIndent()

    private fun techSpec(title: String, input: String) = """
        # $title

        ## Контекст
        $input

        ## Бізнес-мета
        Описати, яку користь має дати реалізація задачі.

        ## Функціональні вимоги
        - Додати основний сценарій користувача.
        - Описати вхідні дані.
        - Описати очікуваний результат.

        ## Нефункціональні вимоги
        - Дані мають оброблятися без втрати.
        - Помилки мають бути зрозумілі користувачу.

        ## Acceptance criteria
        - Користувач може виконати основний сценарій.
        - Результат відповідає описаному очікуванню.
        - Помилки обробляються без аварійного завершення.

        ## Відкриті питання
        - Які ролі користувачів потрібні?
        - Чи потрібні інтеграції?
        - Чи потрібне збереження історії?
    """.trimIndent()

    private fun backlog(title: String, input: String) = """
        Backlog для: $title

        Вхідний опис:
        $input

        1. Уточнити бізнес-мету.
        2. Описати основний сценарій.
        3. Спроєктувати структуру даних.
        4. Реалізувати основну функцію.
        5. Додати обробку помилок.
        6. Протестувати сценарій.
    """.trimIndent()

    private fun userStories(title: String, input: String) = """
        User stories для: $title

        Контекст:
        $input

        - Як користувач, я хочу виконати основну дію, щоб отримати потрібний результат.
        - Як користувач, я хочу бачити помилки, щоб розуміти, що виправити.
        - Як власник продукту, я хочу мати критерії готовності, щоб прийняти роботу.
    """.trimIndent()

    private fun acceptanceCriteria(title: String, input: String) = """
        Acceptance criteria для: $title

        Контекст:
        $input

        - Given користувач має потрібні вхідні дані
        - When він запускає основну дію
        - Then система повертає очікуваний результат

        Помилки:
        - Якщо даних недостатньо, система показує зрозуміле повідомлення.
        - Якщо операція не вдалася, користувач не втрачає введений текст.
    """.trimIndent()

    private fun questions(title: String, input: String) = """
        Уточнюючі питання для: $title

        Опис:
        $input

        - Хто буде користувачем?
        - Яку проблему вирішує задача?
        - Який головний сценарій?
        - Які дані є на вході?
        - Що має бути на виході?
        - Чи потрібні ролі та права доступу?
        - Чи є інтеграції?
        - Які обмеження за часом або бюджетом?
    """.trimIndent()

    private fun consultation(title: String, input: String) = """
        Консультація по задачі: $title

        Що вже зрозуміло:
        $input

        Що виглядає ризиковано:
        - Може бракувати деталей для точної оцінки.
        - Потрібно уточнити MVP.

        Як спростити старт:
        - Вибрати один основний сценарій.
        - Не додавати інтеграції на першому етапі.
        - Спочатку зробити локальний прототип.

        Наступний крок:
        Відповісти на уточнюючі питання і сформувати коротке ТЗ.
    """.trimIndent()
}

object ChatGptPromptBuilder {
    fun build(title: String, input: String, outputType: OutputType): String {
        return """
            Ти досвідчений бізнес-аналітик, продуктовий менеджер і технічний консультант.

            Допоможи перетворити сирий опис користувача в структурований матеріал для розробника.

            Назва задачі:
            $title

            Бажаний формат результату:
            ${outputType.label}

            Сирий опис користувача:
            $input

            Вимоги до відповіді:
            - пиши українською;
            - не вигадуй факти, якщо даних бракує;
            - явно відділяй підтверджене від припущень;
            - якщо чогось не вистачає, додай блок "Уточнюючі питання";
            - результат має бути зрозумілий для передачі розробнику;
            - не ускладнюй MVP зайвими функціями;
            - запропонуй найпростіший перший крок реалізації.
            - якщо до повідомлення прикріплено фото, проаналізуй також саме зображення;
            - якщо фото містить схему, екран, нотатку або документ, врахуй структуру, підписи та взаємозв'язки;
            - якщо фото нечітке або даних із нього недостатньо, додай це в уточнюючі питання.

            Структуруй відповідь так:
            1. Короткий зміст задачі
            2. Мета
            3. Цільові користувачі
            4. Основний сценарій
            5. Функціональні вимоги
            6. Нефункціональні вимоги
            7. Дані та інтеграції
            8. Acceptance criteria
            9. Ризики
            10. Уточнюючі питання
            11. Рекомендований MVP
        """.trimIndent()
    }
}

fun saveBitmapForSharing(context: android.content.Context, bitmap: Bitmap): android.net.Uri {
    val directory = File(context.cacheDir, "shared_images").apply {
        mkdirs()
    }
    val file = File(directory, "taskbrief_photo.png")
    FileOutputStream(file).use { stream ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
    }
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
}

fun createCapturePhotoUri(context: android.content.Context): Uri {
    val directory = File(context.cacheDir, "captured_images").apply {
        mkdirs()
    }
    val file = File(directory, "taskbrief_capture_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
}

fun shareText(context: android.content.Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Поділитися текстом"))
}

fun sharePhoto(context: android.content.Context, bitmap: Bitmap) {
    val photoUri = saveBitmapForSharing(context, bitmap)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, photoUri)
        clipData = ClipData.newUri(context.contentResolver, "TaskBrief photo", photoUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Поділитися фото"))
}

fun sharePhotoUri(context: android.content.Context, photoUri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, photoUri)
        clipData = ClipData.newUri(context.contentResolver, "TaskBrief photo", photoUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Поділитися фото"))
}

fun shareTextAndPhoto(context: android.content.Context, text: String, bitmap: Bitmap) {
    val photoUri = saveBitmapForSharing(context, bitmap)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "*/*"
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_STREAM, photoUri)
        clipData = ClipData.newUri(context.contentResolver, "TaskBrief photo", photoUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Поділитися текстом і фото"))
}

fun shareTextAndPhotoUri(context: android.content.Context, text: String, photoUri: Uri) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "*/*"
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_STREAM, photoUri)
        clipData = ClipData.newUri(context.contentResolver, "TaskBrief photo", photoUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Поділитися текстом і фото"))
}
