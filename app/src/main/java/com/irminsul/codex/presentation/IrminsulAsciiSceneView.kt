package com.irminsul.codex.presentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.*
import kotlin.random.Random

internal class AsciiWallpaperAnimationClock {
    private var accumulatedMillis = 0L
    private var startedAtMillis: Long? = null

    fun start(nowMillis: Long) {
        if (startedAtMillis == null) startedAtMillis = nowMillis
    }

    fun pause(nowMillis: Long) {
        val started = startedAtMillis ?: return
        accumulatedMillis += (nowMillis - started).coerceAtLeast(0L)
        startedAtMillis = null
    }

    fun elapsedMillis(nowMillis: Long): Long {
        val active = startedAtMillis?.let { (nowMillis - it).coerceAtLeast(0L) } ?: 0L
        return accumulatedMillis + active
    }
}

internal const val ASCII_WALLPAPER_FRAME_INTERVAL_MS = 38L

/** Four ASCII environments hosted by the existing Compose wallpaper surface. */
internal class IrminsulAsciiSceneView(context: Context) : View(context) {
    enum class Scene { SAKURA_SUNSET, OCEAN, AURORA, MIDNIGHT }
    private val columns=112
    private var rows=0
    private var cellW=0f
    private var cellH=0f
    private var baseline=0f
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.MONOSPACE; textAlign=Paint.Align.LEFT }
    private val bg=Paint()
    private val glyph=CharArray(1)
    private val sakuraPetalGlyphs = charArrayOf('.', ',', '\'', '`', '*')
    private var cache:Bitmap?=null
    private var dirty=true
    private var scene=Scene.SAKURA_SUNSET
    private var preview=false
    private var running=false
    private val animationClock = AsciiWallpaperAnimationClock()
    private var lastFrame=0L
    private val frame=object:Runnable {
        override fun run() {
            if(!running || !isAttachedToWindow || windowVisibility!=VISIBLE) return
            val now=SystemClock.uptimeMillis()
            if(now-lastFrame>=38L){lastFrame=now;invalidate()}
            postDelayed(this,ASCII_WALLPAPER_FRAME_INTERVAL_MS)
        }
    }
    fun configure(next:Scene,isPreview:Boolean){
        preview=isPreview
        if(scene!=next){scene=next;dirty=true;invalidate()}
        if(preview)pauseAnimation() else resumeAnimation()
    }
    fun resumeAnimation(){if(running||preview||!isAttachedToWindow||windowVisibility!=VISIBLE)return;running=true;animationClock.start(SystemClock.uptimeMillis());lastFrame=0L;post(frame)}
    fun pauseAnimation(){if(running)animationClock.pause(SystemClock.uptimeMillis());running=false;removeCallbacks(frame)}
    override fun onAttachedToWindow(){super.onAttachedToWindow();resumeAnimation()}
    override fun onDetachedFromWindow(){pauseAnimation();cache?.recycle();cache=null;dirty=true;super.onDetachedFromWindow()}
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE)resumeAnimation() else pauseAnimation()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh);cache?.recycle();cache=null
        if(w<=0||h<=0){rows=0;dirty=true;return}
        cellW=w.toFloat()/columns;paint.textSize=cellW*1.55f
        val fm=paint.fontMetrics;cellH=(fm.descent-fm.ascent)*.88f;baseline=-fm.ascent*.88f
        rows=max(1,(h/cellH).toInt()+1)
        cache=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);dirty=true
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas);if(rows<=0)return
        val bitmap=cache?:return
        if(dirty){val staticCanvas=Canvas(bitmap);staticCanvas.drawColor(background());drawStatic(staticCanvas);dirty=false}
        canvas.drawBitmap(bitmap,0f,0f,null)
        val elapsed=animationClock.elapsedMillis(SystemClock.uptimeMillis())
        drawDynamic(canvas,elapsed/1000f)
    }
    private fun background()=when(scene){Scene.SAKURA_SUNSET->Color.rgb(20,11,24);Scene.OCEAN->Color.rgb(4,16,28);Scene.AURORA->Color.rgb(6,10,18);Scene.MIDNIGHT->Color.rgb(4,5,11)}
    private fun put(c:Canvas,x:Float,y:Float,char:Char,color:Int){if(char==' '||x<0f||x>=columns||y<0f||y>=rows)return;glyph[0]=char;paint.color=color;c.drawText(glyph,0,1,x*cellW,y*cellH+baseline,paint)}
    private fun hash(x:Int,y:Int):Float{var n=x*374761393+y*668265263;n=(n xor(n ushr 13))*1274126177;return ((n xor(n ushr 16))and 0x7fffffff)/2147483647f}
    private fun blend(a:Int,b:Int,t:Float):Int{val q=t.coerceIn(0f,1f);return Color.rgb((Color.red(a)*(1-q)+Color.red(b)*q).toInt(),(Color.green(a)*(1-q)+Color.green(b)*q).toInt(),(Color.blue(a)*(1-q)+Color.blue(b)*q).toInt())}
    private fun drawStatic(c:Canvas){
        for(y in 0 until rows)for(x in 0 until columns){
            val nx=x.toFloat()/columns;val ny=y.toFloat()/rows
            when(scene){
                Scene.SAKURA_SUNSET->{val dx=x-columns*.5f;val dy=(y-rows*.62f)*cellH/cellW;val d=sqrt(dx*dx+dy*dy)/min(columns*.19f,rows*.13f)
                    if(ny<.72f&&d<1f)put(c,x.toFloat(),y.toFloat(),if(d<.55f)'@' else if(d<.85f)'%' else '*',if(d<.68f)Color.rgb(255,224,148) else Color.rgb(245,142,82))
                    else if(ny<.72f&&hash(x,y)<ny*.22f)put(c,x.toFloat(),y.toFloat(),if(ny<.28f)'.' else ':',blend(Color.rgb(34,18,44),Color.rgb(204,96,74),ny))}
                Scene.OCEAN->{val t=(ny/.12f).coerceIn(0f,1f);if(y<rows*.12f&&hash(x,y)>t*.55f)put(c,x.toFloat(),y.toFloat(),if(t<.3f)'~' else '.',blend(Color.rgb(168,240,248),Color.rgb(4,16,28),t*.85f))}
                Scene.AURORA->{if(y<rows*.72f&&hash(x,y)>.975f)put(c,x.toFloat(),y.toFloat(),'.',Color.rgb(212,226,245))}
                Scene.MIDNIGHT->{val d=abs(nx*.85f+ny*.55f-.72f);val density=exp(-d*d*26f)*(.35f+.65f*abs(sin(x*1.7f+y*.8f)));if(density>.24f)put(c,x.toFloat(),y.toFloat(),if(density>.56f)';' else '.',if(density>.48f)Color.rgb(112,82,148) else Color.rgb(54,62,108))}
            }
        }
        for(x in 0 until columns){val nx=x.toFloat()/columns
            when(scene){
                Scene.SAKURA_SUNSET->{val d=abs(nx-.5f);val peak=if(d<.36f)(1f-(d/.36f).pow(.75f))*.22f else 0f;val far=rows*(.68f-peak-sin(nx*9f)*.025f-cos(nx*19f)*.01f);val near=rows*(.76f-sin(nx*5.2f+1.1f)*.055f-sin(nx*14f)*.015f);for(y in far.toInt() until rows)put(c,x.toFloat(),y.toFloat(),if(y<near)':' else '#',if(y<near)Color.rgb(74,38,62) else Color.rgb(38,19,34))}
                Scene.OCEAN->{val ridge=rows*(.86f-sin(nx*4.5f)*.06f-cos(nx*13f)*.025f);for(y in ridge.toInt() until rows)put(c,x.toFloat(),y.toFloat(),if(y<ridge+3)'_' else '#',Color.rgb(14,52,68))}
                Scene.AURORA->{val ridge=rows*(.8f+sin(nx*6.4f)*.05f-abs(cos(nx*15f))*.045f);for(y in ridge.toInt() until rows)put(c,x.toFloat(),y.toFloat(),if(y<ridge+3)'/' else '#',Color.rgb(14,22,34))}
                else->Unit
            }
        }
        if(scene==Scene.SAKURA_SUNSET){for(i in 0 until 24){val x=(i*7-10).toFloat();val y=rows*.12f+i*.17f;put(c,x,y,'#',Color.rgb(26,12,20));if(i%3==0)put(c,x+1,y-1,'*',Color.rgb(255,194,212))}}
    }
    private fun drawDynamic(c:Canvas,t:Float){
        when(scene){
            Scene.SAKURA_SUNSET->{
                for(i in 0 until 72){val y=(i*13f+t*(1.6f+i%4*.45f))%rows;val x=(i*17f+t*1.2f+sin(t*1.15f+i)*3.8f+columns*10)%columns;put(c,x,y,sakuraPetalGlyphs[i%5],if(i%3==0)Color.rgb(255,194,212) else Color.rgb(232,132,158))}
                for(i in 0 until 7){val x=(i*23f+t*(.35f+i*.04f))%(columns+18)-9;for(k in 0 until 18)put(c,x+k,rows*(.34f+i%3*.1f),if(k%4==0)'=' else '-',Color.rgb(242,168,140))}
            }
            Scene.OCEAN->{
                for(r in 0 until 6)for(y in 4 until (rows*(.48f+(r%2)*.16f)).toInt() step 2){val x=columns*(.12f+r*.16f)+sin(t*.4f+r)*3.5f+(y-4)*.16f;put(c,x,y.toFloat(),if(y%4==0)':' else '.',Color.rgb(64,168,192))}
                for(i in 0 until 6)for(h in 0 until 28){val x=if(i<3)6+i*6 else columns-20+(i-3)*7;val sway=sin(t*1.1f+h*.25f+i)*h*.18f;put(c,x+sway,(rows-6-h).toFloat(),if(sway>.3f)')' else if(sway<-.3f)'(' else '|',Color.rgb(22,108,102))}
                for(i in 0 until 9){val x=((i*19f+t*(2.4f+i%3)*if(i%2==0)1 else -1)%columns+columns)%columns;val y=rows*(.28f+i%5*.1f)+sin(t*1.8f+i)*.8f;val fish=if(i%2==0)"><>" else "<><";fish.forEachIndexed{k,ch0->put(c,(x+k)%columns,y,ch0,Color.rgb(122,214,224))}}
                for(i in 0 until 3){val x=columns*(.22f+i*.28f)+sin(t*.35f+i)*2.2f;val y=rows*(.24f+i*.12f)+cos(t*.45f+i)*3f;"(_._)".forEachIndexed{k,ch0->put(c,x-2+k,y,ch0,Color.rgb(172,232,255))};for(q in 1..4)put(c,x+sin(t*2.2f-q*.8f+i),y+q,if(q%2==0)'~' else '|',Color.rgb(64,168,192))}
                for(i in 0 until 58){val x=i*37%columns+sin(t*.6f+i)*1.2f;val y=((i*13f-t*(.4f+i%4*.15f))%rows+rows)%rows;put(c,x,y,if(i%4==0)'*' else '.',Color.rgb(92,184,204))}
            }
            Scene.AURORA->{
                for(i in 0 until 140){val x=(i*47%columns).toFloat();val y=(i*31%max(1,(rows*.72f).toInt())).toFloat();val tw=.5f+.5f*sin(t*1.4f+i);if(tw>.35f)put(c,x,y,if(tw>.85f)'+' else '.',Color.rgb(150,205,220))}
                for(x in 0 until columns){val nx=x.toFloat()/columns;val top=rows*.46f+sin(nx*5.2f+t*.42f)*6.5f+cos(nx*9.8f-t*.28f)*3.8f;val env=sin(nx*PI).coerceAtLeast(0f).pow(.65f);for(d in 0 until (rows*.34f).toInt() step 2){val v=(1f-d/(rows*.34f)).pow(1.45f)*env*(.65f+.35f*sin(nx*14f+t*.7f));if(v>.14f)put(c,x.toFloat(),top-d*.55f,":-=+*#"[min(6,(v*7).toInt())],if(d<rows*.11f)Color.rgb(62,224,162) else Color.rgb(72,206,228))}}
            }
            Scene.MIDNIGHT->for(i in 0 until 190){val x=(i*47%columns+t*.16f)%columns;val y=(i*31%rows).toFloat();val tw=.55f+.45f*sin(t*(.9f+i%3*.5f)+i);put(c,x,y,if(i%9==0&&tw>.75f)'*' else if(i%3==0)'+' else '.',Color.rgb((150+70*tw).toInt(),(165+65*tw).toInt(),255))}
        }
    }
}
