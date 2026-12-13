package com.jpaver.trianglelist.datamanager

import com.jpaver.trianglelist.editmodel.*
import com.jpaver.trianglelist.label.*
import com.jpaver.trianglelist.label.PlacementStats as P
import java.io.File
import kotlin.test.Test

class QualityProbeTest {
    @Test fun frozenFlip() {
        val out = File("build/quality.txt")
        out.writeText("")
        for (i in 1..5) {
            val start = System.nanoTime()
            val writer = DxfFileWriter(CsvCodec.build(CsvCodec.parse(File("src/desktopTest/resources/route-cases/case$i.csv").readText(charset("MS932")))).clone())
            writer.setNames("", "", "", "1")
            writer.setStartNumber(1)
            val (_, size) = requireNotNull(writer.simpleRouteScale())
            val h = size.toDouble()
            val ts = writer.trilist_.clone().numbered(1).trilist + writer.trapTris_.map { it.clone() }
            val labels = EditList<CycleShape>()
            val shapes = ts + writer.traps_
            shapes.forEach { labels.add(it) }
            LabelArrange.run(labels, size, enabled = true)
            ts.forEach { it.applyDimTextSize(size) }
            val edges = shapes.flatMap { t -> t.edges().map { it.left to it.right } }
            val boxes = shapes.flatMapIndexed { n,t -> t.emitDimensionSpecs(1f,0).mapNotNull { s ->
                val a = if(t is Triangle && s.side !in 0..2) t.sokutenSpec(h) ?: return@mapNotNull null else s
                (n+1 to s.side) to TextFootprint.box(a.text,h,1,a.place.verticalDxf,a.angle,a.place.dimpoint)
            } }
            val cs = ts.map { P.Circle(it.pointnumber,h*.85,if(it.containsPoint(it.pointnumber)) null else it.pointNumberLeader(h*.85)) }
            var flags=0
            var lifts=0
            var eligible=0
            var overlaps=0
            var hits=0
            var crosses=0
            fun DimAligns.at(k:Int) = when(k){0->a;1->b;else->c}
            fun DimAligns.put(k:Int,v:Int) { when(k){0->a=v;1->b=v;else->c=v} }
            for ((j,t) in ts.withIndex()) {
                val n=j+1
                val c=cs[j]
                val cg=listOf(edges.minOf { P.pointSegmentDistance(c.center,it.first,it.second)-c.radius },
                    boxes.minOf { P.boxCircleGap(it.second,c) },cs.indices.filter { it!=j }.minOf { c.center.lengthTo(cs[it].center)-2*c.radius }).map { it/h }
                if(cg.min()<0) hits++
                if(i==5 && n==174) out.appendText("174 $cg inside=${t.containsPoint(c.center)} finalOptions=${DimensionPlacer.circleOptions(t,c.radius,labels).size}\n")
                c.leader?.let { a -> for(k in 0 until j) cs[k].leader?.let { b ->
                    if(LabelPlacer.properlyCross(a.first,a.second,b.first,b.second)) {
                        crosses++
                        fun angle(line:Pair<com.example.trilib.PointXY,com.example.trilib.PointXY>)=Math.toDegrees(kotlin.math.atan2(line.second.y-line.first.y,line.second.x-line.first.x))
                        out.appendText("cross $n ${k+1} ${angle(a)} ${angle(b)}\n")
                    }
                } }
                for(s in t.emitDimensionSpecs(1f,0).filter { it.side in 0..2 }) {
                    val k=s.side
                    val e=t.edges()[k]
                    fun near(a:com.example.trilib.PointXY,b:com.example.trilib.PointXY):Boolean {
                        val tol=1e-6*maxOf(1.0,e.left.lengthTo(e.right))
                        return kotlin.math.abs(a.x-b.x)<=tol && kotlin.math.abs(a.y-b.y)<=tol
                    }
                    fun gaps(b:LabelBox)=listOf(edges.minOf { (a,z) ->
                        if(near(a,e.left)&&near(z,e.right)||near(z,e.left)&&near(a,e.right)) Double.POSITIVE_INFINITY else P.boxSegmentGap(b,a to z)
                    },boxes.minOf { if(it.first==(n to k)) Double.POSITIVE_INFINITY else P.boxBoxGap(b,it.second) },cs.minOf { P.boxCircleGap(b,it) }).map { it/h }
                    val g=gaps(boxes.first { it.first==(n to k) }.second)
                    if(g.min()<0) overlaps++
                    val watch=i==5 && (n to k) in listOf(165 to 1,167 to 2,179 to 1)
                    if(!watch && s.h<=2 && t.dimLift.at(k)==0) continue
                    val attrs=listOf(t.dimVertical,t.dimHorizontal,t.dimLift,t.dimSlide)
                    val old=attrs.map { it.at(k) }
                    attrs.forEach { it.put(k,0) }
                    t.dimVertical.put(k,4-s.v)
                    val a=t.dimensionSpec(k,null)
                    val f=gaps(TextFootprint.box(a.text,h,1,a.place.verticalDxf,a.angle,a.place.dimpoint))
                    attrs.forEachIndexed { m,d -> d.put(k,old[m]) }
                    if(watch) out.appendText("$n $k ${s.text} $old $g -> ${a.v} $f\n")
                    if(f.min()>=0 && (s.h>2 || old[2]>0)) {
                        eligible++
                        if(s.h>2) flags++
                        if(old[2]>0) lifts++
                    }
                }
            }
            out.appendText("case$i $overlaps $hits $crosses $flags $lifts $eligible ${(System.nanoTime()-start)/1e9}\n")
        }
    }
}
