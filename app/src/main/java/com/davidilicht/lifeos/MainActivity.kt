package com.davidilicht.lifeos

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.os.Build
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Orange = Color(0xFFFF8A32)
private val OrangeDark = Color(0xFFE66E18)
private val Ink = Color(0xFF252525)
private val Muted = Color(0xFF777777)
private val Canvas = Color(0xFFFFF9F4)

data class TaskItem(val id: Long, val title: String, val done: Boolean = false)
data class NoteItem(val id: Long, val title: String, val body: String)
data class HabitItem(val id: Long, val title: String, val completed: Boolean = false)
data class EventItem(val id: Long, val title: String, val timeMillis: Long, val notes: String = "")

class EventReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val channelId = "life_os_events"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "תזכורות יומן", NotificationManager.IMPORTANCE_HIGH))
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(context, channelId) else Notification.Builder(context)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(intent.getStringExtra("title") ?: "תזכורת")
            .setContentText(intent.getStringExtra("notes").orEmpty().ifBlank { "האירוע שלך מתחיל עכשיו" })
            .setAutoCancel(true).build()
        manager.notify(intent.getLongExtra("event_id", System.currentTimeMillis()).toInt(), notification)
    }
}

private fun scheduleEventReminder(context: Context, event: EventItem) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val intent = Intent(context, EventReminderReceiver::class.java)
        .putExtra("event_id", event.id).putExtra("title", event.title).putExtra("notes", event.notes)
    val pending = PendingIntent.getBroadcast(context, event.id.toInt(), intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    alarmManager.cancel(pending)
    if (event.timeMillis > System.currentTimeMillis()) {
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, event.timeMillis, pending)
    }
}

private fun cancelEventReminder(context: Context, eventId: Long) {
    val intent = Intent(context, EventReminderReceiver::class.java)
    val pending = PendingIntent.getBroadcast(context, eventId.toInt(), intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LifeOsApp() }
    }
}

@Composable
private fun LifeOsApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("life_os", 0) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var tasks by remember { mutableStateOf(readTasks(prefs.getString("tasks", "[]") ?: "[]")) }
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var notes by remember { mutableStateOf(readNotes(prefs.getString("notes", "[]") ?: "[]")) }
    var habits by remember { mutableStateOf(readHabits(prefs.getString("habits", "[]") ?: "[]").map { if(prefs.getString("habits_date","") == todayKey) it else it.copy(completed=false) }) }
    var events by remember { mutableStateOf(readEvents(prefs.getString("events", "[]") ?: "[]")) }
    var habitDialog by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf("בית") }
    var taskDialog by remember { mutableStateOf(false) }
    var noteDialog by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<NoteItem?>(null) }
    var editingTask by remember { mutableStateOf<TaskItem?>(null) }
    var editingEvent by remember { mutableStateOf<EventItem?>(null) }
    var eventDialog by remember { mutableStateOf(false) }
    var song by remember { mutableStateOf("עדיין לא נבחר שיר") }
    var status by remember { mutableStateOf("בחר קובץ שמע מהמכשיר") }
    var playing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    fun storeTasks(list: List<TaskItem>) {
        tasks = list
        prefs.edit().putString("tasks", JSONArray().apply { list.forEach { put(JSONObject().put("id",it.id).put("title",it.title).put("done",it.done)) } }.toString()).apply()
    }
    fun storeHabits(list: List<HabitItem>) { habits = list; prefs.edit().putString("habits_date",todayKey).putString("habits", JSONArray().apply { list.forEach { put(JSONObject().put("id",it.id).put("title",it.title).put("completed",it.completed)) } }.toString()).apply() }
    fun storeEvents(list: List<EventItem>) {
        events = list.sortedBy { it.timeMillis }
        prefs.edit().putString("events", JSONArray().apply {
            events.forEach { put(JSONObject().put("id",it.id).put("title",it.title).put("timeMillis",it.timeMillis).put("notes",it.notes)) }
        }.toString()).apply()
    }
    fun storeNotes(list: List<NoteItem>) {
        notes = list
        prefs.edit().putString("notes", JSONArray().apply { list.forEach { put(JSONObject().put("id",it.id).put("title",it.title).put("body",it.body)) } }.toString()).apply()
    }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            val data = JSONObject().put("version", 1)
                .put("tasks", JSONArray().apply { tasks.forEach { put(JSONObject().put("id",it.id).put("title",it.title).put("done",it.done)) } })
                .put("notes", JSONArray().apply { notes.forEach { put(JSONObject().put("id",it.id).put("title",it.title).put("body",it.body)) } })
                .put("habits", JSONArray().apply { habits.forEach { put(JSONObject().put("id",it.id).put("title",it.title).put("completed",it.completed)) } })
                .put("events", JSONArray().apply { events.forEach { put(JSONObject().put("id",it.id).put("title",it.title).put("timeMillis",it.timeMillis).put("notes",it.notes)) } })
            context.contentResolver.openOutputStream(uri)?.use { it.write(data.toString(2).toByteArray(Charsets.UTF_8)) }
            android.widget.Toast.makeText(context,"הגיבוי נשמר",android.widget.Toast.LENGTH_SHORT).show()
        } catch (_: Exception) { android.widget.Toast.makeText(context,"שמירת הגיבוי נכשלה",android.widget.Toast.LENGTH_SHORT).show() }
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("empty")
            val data = JSONObject(raw)
            storeTasks(readTasks(data.optJSONArray("tasks")?.toString() ?: "[]"))
            storeNotes(readNotes(data.optJSONArray("notes")?.toString() ?: "[]"))
            storeHabits(readHabits(data.optJSONArray("habits")?.toString() ?: "[]"))
            val restoredEvents = readEvents(data.optJSONArray("events")?.toString() ?: "[]")
            events.forEach { cancelEventReminder(context, it.id) }
            storeEvents(restoredEvents)
            restoredEvents.forEach { scheduleEventReminder(context, it) }
            android.widget.Toast.makeText(context,"הגיבוי שוחזר בהצלחה",android.widget.Toast.LENGTH_SHORT).show()
        } catch (_: Exception) { android.widget.Toast.makeText(context,"קובץ הגיבוי אינו תקין",android.widget.Toast.LENGTH_SHORT).show() }
    }
    var confirmImport by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            song = uri.lastPathSegment?.substringAfterLast(':') ?: "קובץ שמע"
            player?.release()
            player = MediaPlayer().apply {
                try {
                    setDataSource(context, uri)
                    setOnPreparedListener { it.start(); playing = true; status = "מתנגן עכשיו" }
                    setOnCompletionListener { playing = false; status = "הניגון הסתיים" }
                    setOnErrorListener { _, _, _ -> playing = false; status = "לא ניתן לנגן את הקובץ"; true }
                    prepareAsync()
                    status = "טוען את השיר…"
                } catch (_: Exception) { status = "לא ניתן לפתוח את הקובץ" }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { player?.release(); player = null } }

    MaterialTheme(colorScheme = lightColorScheme(primary=OrangeDark, secondary=Orange, background=Canvas, surface=Color.White, onSurface=Ink)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Scaffold(containerColor=Canvas, bottomBar={
                NavigationBar(containerColor=Color.White) {
                    listOf("בית" to "⌂","משימות" to "✓","פתקים" to "▤","הרגלים" to "◉","עוד" to "•••").forEach { (label,icon) ->
                        NavigationBarItem(selected=page==label,onClick={page=label},icon={Text(icon,fontSize=21.sp)},label={Text(label,fontSize=10.sp)},colors=NavigationBarItemDefaults.colors(selectedIconColor=OrangeDark,selectedTextColor=OrangeDark,indicatorColor=Color(0xFFFFE8D7)))
                    }
                }
            }) { pad ->
                Column(Modifier.fillMaxSize().padding(pad)) {
                    Header(page)
                    when(page) {
                        "בית" -> Home(tasks,notes,{page="משימות"},{page="פתקים"},{page="הרגלים"},{page="עוד"},{taskDialog=true})
                        "משימות" -> TasksScreen(tasks,{taskDialog=true},{t->storeTasks(tasks.map{if(it.id==t.id)t.copy(done=!it.done)else it})},{t->storeTasks(tasks.filterNot{it.id==t.id})},{t->editingTask=t})
                        "פתקים" -> NotesScreen(notes,{noteDialog=true},{n->storeNotes(notes.filterNot{it.id==n.id})},{n->editingNote=n})
                        "הרגלים" -> HabitsScreen(habits,{habitDialog=true},{h->storeHabits(habits.map{if(it.id==h.id)it.copy(completed=!it.completed)else it})},{h->storeHabits(habits.filterNot{it.id==h.id})})
                        "עוד" -> MoreScreen({page="יומן"},{page="מוזיקה"},{exportBackup.launch("life-os-backup.json")},{confirmImport=true})
                        "יומן" -> CalendarScreen(tasks,events,{eventDialog=true},{editingEvent=it},{event ->
                            cancelEventReminder(context,event.id)
                            storeEvents(events.filterNot{it.id==event.id})
                        })
                        else -> MusicScreen(song,status,playing,{picker.launch(arrayOf("audio/*"))},{
                            val p=player
                            if(p==null) picker.launch(arrayOf("audio/*")) else try { if(playing){p.pause();playing=false;status="מושהה"}else{p.start();playing=true;status="מתנגן עכשיו"} } catch(_:Exception){status="שגיאה בניגון"}
                        })
                    }
                }
            }
        }
        if(eventDialog) EventEditDialog(null,{eventDialog=false}) { title,time,notes ->
            val event=EventItem(System.currentTimeMillis(),title,time,notes)
            storeEvents(events+event)
            scheduleEventReminder(context,event)
            eventDialog=false
        }
        if(editingEvent!=null) EventEditDialog(editingEvent!!,{editingEvent=null}) { title,time,notes ->
            val oldEvent=editingEvent!!
            cancelEventReminder(context,oldEvent.id)
            val updated=oldEvent.copy(title=title,timeMillis=time,notes=notes)
            storeEvents(events.map{if(it.id==oldEvent.id)updated else it})
            scheduleEventReminder(context,updated)
            editingEvent=null
        }
        if(taskDialog) EntryDialog("משימה חדשה","מה צריך לעשות?",false,{taskDialog=false}) { title,_ -> storeTasks(tasks+TaskItem(System.currentTimeMillis(),title));taskDialog=false }
        if(noteDialog) EntryDialog("פתק חדש","כותרת הפתק",true,{noteDialog=false}) { title,body -> storeNotes(notes+NoteItem(System.currentTimeMillis(),title,body));noteDialog=false }
        if(habitDialog) EntryDialog("הרגל חדש","לדוגמה: הליכה או לימוד",false,{habitDialog=false}) { title,_ -> storeHabits(habits+HabitItem(System.currentTimeMillis(),title));habitDialog=false }
        if(confirmImport) AlertDialog(onDismissRequest={confirmImport=false},title={Text("שחזור גיבוי")},text={Text("השחזור יחליף את המשימות, הפתקים וההרגלים הקיימים. להמשיך?")},confirmButton={TextButton(onClick={confirmImport=false;importBackup.launch(arrayOf("application/json"))}){Text("בחירת קובץ")}},dismissButton={TextButton(onClick={confirmImport=false}){Text("ביטול")}})
        if(editingTask!=null) TaskEditDialog(editingTask!!,{editingTask=null}) { title -> val oldTask=editingTask!!;storeTasks(tasks.map{if(it.id==oldTask.id)oldTask.copy(title=title)else it});editingTask=null }
        if(editingNote!=null) NoteEditDialog(editingNote!!,{editingNote=null}) { title,body -> val oldNote=editingNote!!;storeNotes(notes.map{if(it.id==oldNote.id)oldNote.copy(title=title,body=body)else it});editingNote=null }
    }
}

@Composable private fun Header(page:String) {
    Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal=18.dp,vertical=12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
        Column { Text("LIFE OS",fontSize=20.sp,fontWeight=FontWeight.Black,color=OrangeDark,letterSpacing=1.sp);Text(page,fontSize=12.sp,color=Muted) }
        Box(Modifier.size(38.dp).background(Color(0xFFFFE8D7),CircleShape),contentAlignment=Alignment.Center){Text("✦",color=OrangeDark,fontSize=20.sp)}
    }
}

@Composable private fun Home(tasks:List<TaskItem>,notes:List<NoteItem>,goTasks:()->Unit,goNotes:()->Unit,goHabits:()->Unit,goMore:()->Unit,add:()->Unit) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp),contentPadding=PaddingValues(top=18.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(13.dp)) {
        item { Column { Text(greeting(),fontSize=25.sp,fontWeight=FontWeight.Bold);Text("המרכז האישי שלך. הכל במקום אחד.",fontSize=13.sp,color=Muted) } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) { Stat("משימות פתוחות",tasks.count{!it.done}.toString(),Modifier.weight(1f));Stat("פתקים",notes.size.toString(),Modifier.weight(1f)) } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) { Tile("המשימות שלי","לנהל את היום","✓",Modifier.weight(1f),goTasks);Tile("הפתקים שלי","רעיונות ומחשבות","▤",Modifier.weight(1f),goNotes) } }
        item { Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) { Tile("מעקב הרגלים","צעדים קטנים","◉",Modifier.weight(1f),goHabits);Tile("כלים נוספים","יומן ונגן","⚙",Modifier.weight(1f),goMore) } }
        item { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) { Text("המשימות הבאות",fontSize=17.sp,fontWeight=FontWeight.Bold);TextButton(onClick=goTasks){Text("לכל המשימות")} } }
        if(tasks.none{!it.done}) item { Empty("אין משימות פתוחות","אפשר להוסיף משימה קטנה ולהתחיל.") }
        else items(tasks.filter{!it.done}.take(3),key={it.id}) { t -> Row(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(14.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(8.dp).background(Orange,CircleShape));Spacer(Modifier.width(10.dp));Text(t.title,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)} }
        item { Button(onClick=add,modifier=Modifier.fillMaxWidth().height(49.dp),shape=RoundedCornerShape(14.dp)){Text("+  משימה חדשה")} }
    }
}
@Composable private fun Stat(title:String,value:String,modifier:Modifier=Modifier) { Column(modifier.background(Color.White,RoundedCornerShape(17.dp)).padding(15.dp)){Text("✦",color=OrangeDark,fontSize=19.sp);Text(value,fontSize=25.sp,fontWeight=FontWeight.Bold);Text(title,fontSize=11.sp,color=Muted)} }
@Composable private fun Tile(title:String,sub:String,icon:String,modifier:Modifier=Modifier,onClick:()->Unit) { Column(modifier.background(Color.White,RoundedCornerShape(17.dp)).clickable(onClick=onClick).padding(15.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){Text(icon,fontSize=23.sp,color=OrangeDark);Text(title,fontWeight=FontWeight.Bold,fontSize=14.sp);Text(sub,fontSize=11.sp,color=Muted)} }

@Composable private fun TasksScreen(tasks:List<TaskItem>,add:()->Unit,toggle:(TaskItem)->Unit,delete:(TaskItem)->Unit,edit:(TaskItem)->Unit) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("הכל") }
    val shown=tasks.filter { it.title.contains(query,true) && when(filter) { "פתוחות" -> !it.done; "הושלמו" -> it.done; else -> true } }.sortedBy { it.done }
    Column(Modifier.fillMaxSize().padding(horizontal=15.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Text("${tasks.count{!it.done}} משימות לביצוע",color=Muted,fontSize=13.sp)
            Button(onClick=add,shape=RoundedCornerShape(12.dp)){Text("+ הוסף")}
        }
        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("חיפוש משימה…")},shape=RoundedCornerShape(13.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.padding(vertical=7.dp)) {
            listOf("הכל","פתוחות","הושלמו").forEach { FilterChip(selected=filter==it,onClick={filter=it},label={Text(it)}) }
        }
        if(shown.isEmpty()) Empty(if(tasks.isEmpty())"הרשימה ריקה" else "לא נמצאו משימות","הוסף משימה או שנה את החיפוש.")
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=16.dp)) {
            items(shown,key={it.id}) { t ->
                Row(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(14.dp)).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(t.done,{toggle(t)},colors=CheckboxDefaults.colors(checkedColor=OrangeDark))
                    Text(t.title,Modifier.weight(1f).padding(horizontal=7.dp).clickable{edit(t)},fontSize=14.sp)
                    Text("×",Modifier.clickable{delete(t)}.padding(8.dp),fontSize=20.sp,color=Muted)
                }
            }
        }
    }
}
@Composable private fun NotesScreen(notes:List<NoteItem>,add:()->Unit,delete:(NoteItem)->Unit,edit:(NoteItem)->Unit) {
    var query by remember { mutableStateOf("") }
    val shown=notes.filter { it.title.contains(query,true)||it.body.contains(query,true) }.reversed()
    Column(Modifier.fillMaxSize().padding(horizontal=15.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Text("${notes.size} פתקים שמורים",color=Muted,fontSize=13.sp)
            Button(onClick=add,shape=RoundedCornerShape(12.dp)){Text("+ פתק חדש")}
        }
        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("חיפוש בפתקים…")},shape=RoundedCornerShape(13.dp))
        if(shown.isEmpty()) Empty("אין פתקים להצגה","שמור כאן רעיון, מחשבה או תזכורת.")
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(top=9.dp,bottom=16.dp)) {
            items(shown,key={it.id}) { n ->
                Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(15.dp)).clickable{edit(n)}.padding(14.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(n.title,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                        Text("✎",Modifier.clickable{edit(n)}.padding(5.dp),color=Muted)
                        Text("×",Modifier.clickable{delete(n)}.padding(5.dp),fontSize=20.sp,color=Muted)
                    }
                    if(n.body.isNotBlank()) Text(n.body,color=Muted,fontSize=13.sp,modifier=Modifier.padding(top=6.dp),maxLines=4,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}
@Composable private fun TaskEditDialog(task:TaskItem,onDismiss:()->Unit,onSave:(String)->Unit) {
    var title by remember(task.id) { mutableStateOf(task.title) }
    AlertDialog(onDismissRequest=onDismiss,title={Text("עריכת משימה",fontWeight=FontWeight.Bold)},text={OutlinedTextField(title,{title=it},label={Text("תיאור המשימה")},singleLine=true)},confirmButton={TextButton(onClick={if(title.isNotBlank())onSave(title.trim())},enabled=title.isNotBlank()){Text("שמירה")}},dismissButton={TextButton(onClick=onDismiss){Text("ביטול")}},containerColor=Color.White)
}
@Composable private fun NoteEditDialog(note:NoteItem,onDismiss:()->Unit,onSave:(String,String)->Unit) {
    var title by remember(note.id) { mutableStateOf(note.title) }
    var body by remember(note.id) { mutableStateOf(note.body) }
    AlertDialog(onDismissRequest=onDismiss,title={Text("עריכת פתק",fontWeight=FontWeight.Bold)},text={
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
            OutlinedTextField(title,{title=it},label={Text("כותרת")},singleLine=true)
            OutlinedTextField(body,{body=it},label={Text("תוכן הפתק")},minLines=4)
        }
    },confirmButton={TextButton(onClick={if(title.isNotBlank())onSave(title.trim(),body.trim())},enabled=title.isNotBlank()){Text("שמירה")}},dismissButton={TextButton(onClick=onDismiss){Text("ביטול")}},containerColor=Color.White)
}
@Composable private fun HabitsScreen(habits:List<HabitItem>,add:()->Unit,toggle:(HabitItem)->Unit,delete:(HabitItem)->Unit) {
    val done=habits.count{it.completed}
    Column(Modifier.fillMaxSize().padding(16.dp)) { Text("ההרגלים שלי",fontSize=22.sp,fontWeight=FontWeight.Bold); Text("התקדמות יומית: "+done+" מתוך "+habits.size,color=Muted,fontSize=12.sp); LinearProgressIndicator(progress={if(habits.isEmpty())0f else done.toFloat()/habits.size},Modifier.fillMaxWidth().padding(vertical=10.dp),color=OrangeDark); Button(onClick=add,Modifier.fillMaxWidth()){Text("+ הוסף הרגל")}; if(habits.isEmpty()) Empty("עוד אין הרגלים","הוסף הרגל קטן שתרצה לעקוב אחריו."); else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){items(habits,key={it.id}){h->Row(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(14.dp)).padding(10.dp),verticalAlignment=Alignment.CenterVertically){Checkbox(h.completed,{toggle(h)},colors=CheckboxDefaults.colors(checkedColor=OrangeDark));Text(h.title,Modifier.weight(1f));Text("×",Modifier.clickable{delete(h)}.padding(8.dp),color=Muted)}}} }
}
@Composable private fun MoreScreen(calendar:()->Unit,music:()->Unit,export:()->Unit,import:()->Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("כלים נוספים",fontSize=22.sp,fontWeight=FontWeight.Bold)
        Tile("יומן יומי","משימות היום","▦",Modifier.fillMaxWidth(),calendar)
        Tile("נגן מוזיקה","קובצי שמע מהמכשיר","♫",Modifier.fillMaxWidth(),music)
        Divider(color=Color(0xFFFFE8D7))
        Text("גיבוי ונתונים",fontSize=17.sp,fontWeight=FontWeight.Bold)
        OutlinedButton(onClick=export,modifier=Modifier.fillMaxWidth()){Text("ייצוא גיבוי לקובץ")}
        OutlinedButton(onClick=import,modifier=Modifier.fillMaxWidth()){Text("שחזור מקובץ גיבוי")}
        Text("השחזור מחליף את הנתונים הקיימים. הגיבוי נשמר כקובץ JSON שאפשר להעביר למכשיר אחר.",fontSize=11.sp,color=Muted)
    }
}

@Composable private fun CalendarScreen(tasks:List<TaskItem>,events:List<EventItem>,add:()->Unit,edit:(EventItem)->Unit,delete:(EventItem)->Unit) {
    val date=remember{SimpleDateFormat("EEEE, d בMMMM",Locale("he","IL")).format(Date())}
    val upcoming=events.filter{it.timeMillis>=System.currentTimeMillis()-60_000}.sortedBy{it.timeMillis}
    Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Column { Text("היומן שלי",fontSize=22.sp,fontWeight=FontWeight.Bold);Text(date,color=Muted,fontSize=12.sp) }
            Button(onClick=add,shape=RoundedCornerShape(12.dp)){Text("+ אירוע")}
        }
        Text("האירועים הקרובים",fontWeight=FontWeight.Bold,fontSize=16.sp)
        if(upcoming.isEmpty()) Empty("אין אירועים מתוכננים","אפשר להוסיף אירוע ולקבל תזכורת בזמן.")
        else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(upcoming,key={it.id}) { event ->
                Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(14.dp)).clickable{edit(event)}.padding(13.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(event.title,fontWeight=FontWeight.Bold,fontSize=15.sp)
                            Text(SimpleDateFormat("EEE, d בMMMM • HH:mm",Locale("he","IL")).format(Date(event.timeMillis)),color=OrangeDark,fontSize=12.sp)
                        }
                        Text("✎",Modifier.clickable{edit(event)}.padding(7.dp),color=Muted)
                        Text("×",Modifier.clickable{delete(event)}.padding(7.dp),color=Muted,fontSize=19.sp)
                    }
                    if(event.notes.isNotBlank()) Text(event.notes,color=Muted,fontSize=12.sp,modifier=Modifier.padding(top=5.dp))
                }
            }
        }
        Text("משימות פתוחות",fontWeight=FontWeight.Bold,fontSize=16.sp)
        val open=tasks.filter{!it.done}
        if(open.isEmpty()) Text("אין משימות פתוחות כרגע.",color=Muted,fontSize=13.sp)
        else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            items(open,key={it.id}) { Text("•  ${it.title}",Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(10.dp)).padding(10.dp),fontSize=13.sp) }
        }
    }
}

@Composable private fun EventEditDialog(event:EventItem?,onDismiss:()->Unit,onSave:(String,Long,String)->Unit) {
    val context=LocalContext.current
    var title by remember(event?.id){mutableStateOf(event?.title.orEmpty())}
    var notes by remember(event?.id){mutableStateOf(event?.notes.orEmpty())}
    var timeMillis by remember(event?.id){mutableStateOf(event?.timeMillis ?: (System.currentTimeMillis()+60*60*1000L))}
    val dateText=SimpleDateFormat("d בMMMM yyyy",Locale("he","IL")).format(Date(timeMillis))
    val timeText=SimpleDateFormat("HH:mm",Locale("he","IL")).format(Date(timeMillis))
    AlertDialog(onDismissRequest=onDismiss,title={Text(if(event==null)"אירוע חדש" else "עריכת אירוע",fontWeight=FontWeight.Bold)},text={
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
            OutlinedTextField(title,{title=it},label={Text("שם האירוע")},singleLine=true)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick={
                    val c=java.util.Calendar.getInstance().apply{timeInMillis=timeMillis}
                    DatePickerDialog(context,{_,y,m,d->c.set(y,m,d);timeMillis=c.timeInMillis},c.get(java.util.Calendar.YEAR),c.get(java.util.Calendar.MONTH),c.get(java.util.Calendar.DAY_OF_MONTH)).show()
                },modifier=Modifier.weight(1f)){Text(dateText,fontSize=11.sp)}
                OutlinedButton(onClick={
                    val c=java.util.Calendar.getInstance().apply{timeInMillis=timeMillis}
                    TimePickerDialog(context,{_,h,m->c.set(java.util.Calendar.HOUR_OF_DAY,h);c.set(java.util.Calendar.MINUTE,m);c.set(java.util.Calendar.SECOND,0);timeMillis=c.timeInMillis},c.get(java.util.Calendar.HOUR_OF_DAY),c.get(java.util.Calendar.MINUTE),true).show()
                }){Text(timeText)}
            }
            OutlinedTextField(notes,{notes=it},label={Text("הערות (לא חובה)")},minLines=2)
            Text("תישלח התראה במכשיר בזמן האירוע.",fontSize=11.sp,color=Muted)
        }
    },confirmButton={TextButton(onClick={if(title.isNotBlank())onSave(title.trim(),timeMillis,notes.trim())},enabled=title.isNotBlank()){Text("שמירה")}},dismissButton={TextButton(onClick=onDismiss){Text("ביטול")}},containerColor=Color.White)
}
@Composable private fun MusicScreen(song:String,status:String,playing:Boolean,pick:()->Unit,toggle:()->Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        Box(Modifier.size(145.dp).background(Color(0xFFFFE8D7),RoundedCornerShape(35.dp)),contentAlignment=Alignment.Center){Text("♫",fontSize=75.sp,color=OrangeDark)}
        Spacer(Modifier.height(22.dp));Text("הנגן שלך",fontSize=23.sp,fontWeight=FontWeight.Bold);Text(song,Modifier.padding(top=8.dp),fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis);Text(status,Modifier.padding(top=5.dp),fontSize=12.sp,color=Muted)
        Spacer(Modifier.height(20.dp));Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){Button(onClick=pick,shape=RoundedCornerShape(13.dp)){Text("בחירת שיר")};OutlinedButton(onClick=toggle,shape=RoundedCornerShape(13.dp)){Text(if(playing)"השהיה Ⅱ" else "נגן ▶")}}
        Text("הנגן מנגן קובצי שמע שתבחר מהמכשיר.",Modifier.padding(top=13.dp),fontSize=11.sp,color=Muted)
    }
}
@Composable private fun EntryDialog(title:String,hint:String,multiline:Boolean,onDismiss:()->Unit,onSave:(String,String)->Unit) {
    var name by remember{mutableStateOf("")};var body by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=onDismiss,title={Text(title,fontWeight=FontWeight.Bold)},text={Column(verticalArrangement=Arrangement.spacedBy(9.dp)){OutlinedTextField(name,{name=it},label={Text(hint)},singleLine=true);if(multiline)OutlinedTextField(body,{body=it},label={Text("תוכן הפתק")},minLines=3)}},confirmButton={TextButton(onClick={if(name.isNotBlank())onSave(name.trim(),body.trim())},enabled=name.isNotBlank()){Text("שמירה")}},dismissButton={TextButton(onClick=onDismiss){Text("ביטול")}},containerColor=Color.White)
}
@Composable private fun Empty(title:String,sub:String) { Column(Modifier.fillMaxWidth().padding(vertical=40.dp),horizontalAlignment=Alignment.CenterHorizontally){Text("✦",fontSize=34.sp,color=Orange);Spacer(Modifier.height(9.dp));Text(title,fontWeight=FontWeight.Bold,fontSize=16.sp);Text(sub,color=Muted,fontSize=12.sp,modifier=Modifier.padding(top=5.dp))} }
private fun greeting():String { val h=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);return when(h){in 5..11->"בוקר טוב ☀️";in 12..16->"צהריים טובים";in 17..21->"ערב טוב";else->"לילה טוב 🌙"} }
private fun readTasks(raw:String):List<TaskItem> = try { val a=JSONArray(raw);(0 until a.length()).map{val o=a.getJSONObject(it);TaskItem(o.getLong("id"),o.getString("title"),o.optBoolean("done"))} }catch(_:Exception){emptyList()}
private fun readNotes(raw:String):List<NoteItem> = try { val a=JSONArray(raw);(0 until a.length()).map{val o=a.getJSONObject(it);NoteItem(o.getLong("id"),o.getString("title"),o.optString("body"))} }catch(_:Exception){emptyList()}
private fun readHabits(raw:String):List<HabitItem> = try { val a=JSONArray(raw);(0 until a.length()).map{val o=a.getJSONObject(it);HabitItem(o.getLong("id"),o.getString("title"),o.optBoolean("completed"))} }catch(_:Exception){emptyList()}
private fun readEvents(raw:String):List<EventItem> = try { val a=JSONArray(raw);(0 until a.length()).map{val o=a.getJSONObject(it);EventItem(o.getLong("id"),o.getString("title"),o.getLong("timeMillis"),o.optString("notes"))} }catch(_:Exception){emptyList()}
