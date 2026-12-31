package work.maister.polka.local

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Temporary debug-only test target; never included in production sources. */
class PullRefreshHarness : ComponentActivity() {
    override fun onCreate(state:Bundle?) {
        super.onCreate(state);enableEdgeToEdge()
        val gate=72f
        check(PullMath.intent(143f,gate,true)==PullIntent.None)
        check(PullMath.intent(144f,gate,true)==PullIntent.Refresh)
        check(PullMath.intent(395f,gate,true)==PullIntent.Refresh)
        check(PullMath.intent(396f,gate,true)==PullIntent.Vault)
        check(PullMath.intent(720f,gate,false)==PullIntent.Refresh)
        check(PullMath.displacement(0f,gate,true)==0f)
        check(PullMath.displacement(144f,gate,true)==72f)
        check(PullMath.displacement(7200f,gate,true)<180f)
        var previous=0f
        for(i in 0..5000) {
            val next=PullMath.displacement(i.toFloat(),gate,true)
            check(next>=previous && next<180f);previous=next
        }
        setContent { Look {
            val t=LocalTones.current
            var refreshCount by remember{mutableIntStateOf(0)}
            var vaultCount by remember{mutableIntStateOf(0)}
            var deep by remember{mutableStateOf(true)}
            var grid by remember{mutableStateOf(false)}
            var enabled by remember{mutableStateOf(true)}
            val lazy=rememberLazyGridState()
            Column(Modifier.fillMaxSize().background(t.ground).systemBarsPadding()){
                Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){
                    Text("refresh=$refreshCount vault=$vaultCount")
                    TextButton(onClick={grid=!grid}){Text(if(grid)"GRID" else "LIST")}
                    TextButton(onClick={deep=!deep}){Text(if(deep)"DEEP ON" else "DEEP OFF")}
                }
                TextButton(onClick={enabled=!enabled}){Text(if(enabled)"GESTURE ENABLED" else "GESTURE BLOCKED")}
                PullRefreshPane(Modifier.fillMaxSize(),enabled=enabled,atTop={!lazy.canScrollBackward},refresh={refreshCount++;delay(500)},
                    deepAction=if(deep){{vaultCount++}} else null){
                    LazyVerticalGrid(if(grid)GridCells.Fixed(3) else GridCells.Fixed(1),state=lazy,modifier=Modifier.fillMaxSize()){
                        items(100,key={it}){i-> Text("Строка $i",Modifier.fillMaxWidth().height(76.dp).padding(14.dp))}
                    }
                }
            }
        }}
    }
}
