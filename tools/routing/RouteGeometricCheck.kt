package com.example.campusindoornavigation.routing
import java.io.File

fun main(args:Array<String>) {
    val g=readFixture(File(args[1])).first
    val geo=RouteGeometry.fromSvg(g,(1..5).map { RouteFloorSvg(it,File(args[0],"svg/floor-$it.svg").readText()) })
    check(geo.reviewed)
    for (gate in listOf(RoutePosition(118.48,202.5,1),RoutePosition(507.68,202.5,1),RoutePosition(866.64,264.0,5))) {
        check(geo.approach(gate,g.nodes)==null) { "Gate accessible: $gate" }
    }
    println("WC outer sample walkable: "+geo.validPosition(RoutePosition(615.0,142.35,1)))
    val ids=g.openIds()
    val nodes=g.nodes.filter { it.id in ids }
    fun test(f:Int,x:Double,z:Double,limit:Double,id:String?=null) {
        val p=RoutePosition(x,z,f)
        val a=checkNotNull(geo.approach(p,nodes)) { "No match at $p" }
        println("$p -> ${a.node.id}: ${a.length} via ${a.points}")
        check(a.length<=limit && a.node.id in ids && (id==null || id==a.node.id))
        check(a.points.first()==p && a.points.last()==RoutePosition(a.node.x,a.node.z,f))
        check(kotlin.math.abs(a.points.zipWithNext().sumOf { (u,v) -> kotlin.math.hypot(u.x-v.x,u.z-v.z) }-a.length)<1e-6)
    }
    for(f in 2..3) {
        check("F$f-EXIT-B-S" !in ids)
        test(f,878.24,614.21,61.0,"F$f-C-009")
        test(f,879.239,614.211,61.0)
    }
    for ((x,z) in listOf(227.72954412811387 to 248.75609192839198,
                         227.72954412811387 to 248.2575827261307,
                         219.2396269128114 to 253.74118395100504,
                         219.2396269128114 to 253.24267474874372)) {
        test(1,x,z,20.0,"A120")
    }
    test(1,951.0,513.0,2.0,"B105")
    for (id in listOf("TEMP-A119-S","B103")) {
        check(id !in ids && "$id#door" !in ids)
        val room = g.nodes.single { it.id == id }
        check(geo.approach(RoutePosition(room.x,room.z,1),nodes)==null)
    }
    check("ENTRANCE-A-N" !in ids)
    test(1,935.3891143683275,191.4275336683417,11.1,"F1-C-004")
    test(1,934.8897074733097,191.4275336683417,11.1,"F1-C-004")
    check(geo.approach(RoutePosition(935.16,177.14684,1),nodes)==null)
    for (p in listOf(RoutePosition(118.3594341192171,366.9027728643216,1),
                     RoutePosition(117.8600272241993,360.92066243718597,1),
                     RoutePosition(117.8600272241993,364.9087360552764,1))) {
        check(geo.validPosition(p) && geo.approach(p,nodes)==null) { "Locked landing: $p" }
        println("Locked stair $p -> NO_SAFE_MATCH")
    }
    test(1,884.949,396.81,3.0,"F1-C-052")
    for (p in listOf(RoutePosition(45.945434341637,193.42157047738694,4),
                     RoutePosition(45.945434341637,233.30230665829146,4),
                     RoutePosition(109.8695169039146,225.32615942211058,5))) {
        val a=geo.approach(p,nodes)
        println("TRACE $p -> ${a?.node?.id} via ${a?.points}")
    }
    test(4,967.212852,176.417007,50.0)
    test(1,577.435913,176.542068,50.0)
    test(1,112.46661,175.042654,80.0)
    test(3,735.0,260.0,31.0,"A306")
    check(geo.approach(RoutePosition(-100.0,-100.0,1),nodes)==null)
    check(geo.approach(RoutePosition(735.0,260.0,3),emptyList())==null)
}
