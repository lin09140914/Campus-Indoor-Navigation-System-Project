package com.example.campusindoornavigation.routing

import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

private fun g(nodes:List<RouteNode>,edges:List<RouteEdge>,draft:Boolean=false)=RouteGraph("test","v2",if(draft) "test_LOCAL_PENDING" else "test_LOCAL",nodes,edges,if(draft) "svg-unit" else "m",if(draft) "draft" else null)
private fun n(id:String,x:Double,z:Double,f:Int=1,type:String="walk")=RouteNode(id,x,z,f,type)
private fun places(g:RouteGraph)=RouteDestinations(g.buildingId,g.mapVersion,g.nodes.map { RouteLocation("L_${it.id}",it.id,it.floor,it.id,"room") })
private fun start(g:RouteGraph,x:Double,z:Double,f:Int=1)=RouteStart(g.buildingId,g.mapVersion,g.coordinateSystemId,RoutePosition(x,z,f),0.9,"2026-12-02T12:00:00Z")
private fun svg(g:RouteGraph,f:Int,wall:String,regions:String,viewBox:String="0 0 100 100")="""<svg xmlns="http://www.w3.org/2000/svg" data-building-id="${g.buildingId}" data-map-version="${g.mapVersion}" data-floor="$f" viewBox="$viewBox"><g id="walls">$wall</g><g id="rooms">$regions</g><g id="corridors"/><g id="stairs"/><g id="elevators"/></svg>"""
private fun rect(x:Number,y:Number,w:Number,h:Number)="""<rect x="$x" y="$y" width="$w" height="$h"/>"""
private fun wall(x:Number,y:Number,w:Number,h:Number)="""<path d="M $x,$y L ${x.toDouble()+w.toDouble()},$y L ${x.toDouble()+w.toDouble()},${y.toDouble()+h.toDouble()} L $x,${y.toDouble()+h.toDouble()} Z"/>"""
private var count=0
private fun checkCase(label:String,block:()->Unit) { block(); count++; println("PASS $label") }
private fun rejects(block:()->Unit) { check(runCatching(block).exceptionOrNull() is IllegalArgumentException) }
private fun synthetic() {
    val a=n("A",2.0,5.0); val b=n("B",7.0,5.0); val c=n("C",2.0,9.0)
    val d=n("D",7.0,9.0); val f=n("F",2.0,5.0,2)
    val graph=g(listOf(a,b,c,d,f),listOf(RouteEdge("A","B",5.0,"walk"),RouteEdge("A","C",4.0,"walk"),RouteEdge("C","D",5.0,"walk"),RouteEdge("D","B",4.0,"walk")))
    val wall=wall(5,0,1,8); val region=rect(0,0,12,12)
    val transform=RouteSvgTransform(0.0,0.0,1.0,0.0)
    val geometry=RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,svg(graph,1,wall,region),transform),RouteFloorSvg(2,svg(graph,2,wall(50,50,1,1),region),transform)))
    val planner=RoutePlanner(places(graph),geometry=geometry)
    fun route(x:Double,z:Double,goal:String="B",floor:Int=1,mode:String="any")=planner.findRoute(graph,start(graph,x,z,floor),"L_$goal",mode)
    checkCase("legacy exact-node behavior") { val p=RoutePlanner(places(graph)); check(p.findRoute(graph,start(graph,2.0,5.0),"L_A","any")!!.length==0.0); check(p.findRoute(graph,start(graph,4.9,5.0),"L_B","any")==null) }
    checkCase("nearest candidate across wall rejected; safe alternative route") { val r=route(4.9,5.0)!!; check(r.path.map{it.id}==listOf("A","C","D","B") && r.length==13.0) }
    checkCase("independent rectangle oracle: 625 localization points") {
        // In this rectangular fixture, intersect parameter intervals with [5,6] x [0,8].
        // This is independent of the production polygon-edge and point-in-polygon implementation.
        fun hits(x:Double,z:Double,node:RouteNode):Boolean {
            var lo=0.0; var hi=1.0
            for((origin,delta,bounds) in listOf(Triple(x,node.x-x,5.0 to 6.0),Triple(z,node.z-z,0.0 to 8.0))) {
                val (min,max)=bounds
                if(delta==0.0) { if(origin<min || origin>max) return false }
                else {
                    val t0=(min-origin)/delta; val t1=(max-origin)/delta
                    lo=maxOf(lo,minOf(t0,t1)); hi=minOf(hi,maxOf(t0,t1))
                    if(lo>hi) return false
                }
            }
            return true
        }
        var valid=0; var rejected=0
        for(i in 0..24) for(j in 0..24) {
            val x=i*0.5; val z=j*0.5
            val expected=graph.nodes.filter{it.floor==1 && !hits(x,z,it)}
                .minWithOrNull(compareBy<RouteNode>{hypot(it.x-x,it.z-z)}.thenBy{it.id})
            val actual=geometry.match(RoutePosition(x,z,1),graph.nodes)
            check(actual==expected) { "Rectangle matching mismatch at ($x,$z): expected $expected, got $actual" }
            val r=route(x,z)
            check(r?.path?.firstOrNull()==expected) { "Route source mismatch at ($x,$z)" }
            if(expected==null) rejected++ else valid++
        }
        println("  independent points: 625, matched=$valid, rejected=$rejected")
    }
    checkCase("same-floor match even when another floor has exact coordinates") { check(route(2.1,5.0,"A")!!.path.single().id=="A") }
    checkCase("wall interior returns null") { check(route(5.5,5.0)==null) }
    checkCase("wall boundary returns null") { check(route(5.0,5.0)==null) }
    checkCase("wall corner contact returns null") { check(route(5.0,8.0)==null) }
    checkCase("outside allowed regions returns null") { check(route(13.0,5.0)==null) }
    checkCase("unknown floor returns null") { check(route(2.0,5.0,floor=3)==null) }
    checkCase("disconnected real floors return null") { check(route(2.1,5.0,"F")==null) }
    checkCase("door/gap passes") { check(route(5.5,9.0,"D")!!.path.single().id=="D") }
    checkCase("invalid graph metadata rejected") { rejects { planner.findRoute(graph.copy(mapVersion="old"),start(graph,2.0,5.0),"L_A","any") } }
    checkCase("missing geometry floor rejected") { rejects { RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,svg(graph,1,wall,region),transform))) } }
    checkCase("metre transform required") { rejects { RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,svg(graph,1,wall,region)),RouteFloorSvg(2,svg(graph,2,wall,region)))) } }
    checkCase("unsupported wall SVG fails closed") { rejects { RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,svg(graph,1,"<path d='M 0,0 C 1,1 2,2 3,3 Z'/>",region),transform),RouteFloorSvg(2,svg(graph,2,wall,region),transform))) } }
    checkCase("DTD blocked") { rejects { RouteGeometry.fromSvg(graph,listOf(RouteFloorSvg(1,"<!DOCTYPE svg>"+svg(graph,1,wall,region),transform),RouteFloorSvg(2,svg(graph,2,wall,region),transform))) } }
    checkCase("ambiguous exact node remains rejected") { val gg=graph.copy(nodes=graph.nodes+n("X",2.0,5.0)); check(RoutePlanner(places(gg),geometry=geometry).findRoute(gg,start(gg,2.0,5.0),"L_A","any")==null) }
    checkCase("separate walkable polygons with gap cannot be joined") {
        val gg=g(listOf(n("X",8.0,1.0)),emptyList()); val ss=svg(gg,1,wall(50,50,1,1),rect(0,0,3,2)+rect(4,0,6,2)); val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,ss,transform)))
        check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,1.0,1.0),"L_X","any")==null)
    }
    checkCase("adjacent walkable polygons share doorway") {
        val gg=g(listOf(n("X",8.0,1.0)),emptyList()); val ss=svg(gg,1,wall(50,50,1,1),rect(0,0,3,2)+rect(3,0,7,2)); val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,ss,transform)))
        check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,1.0,1.0),"L_X","any")!!.length==0.0)
    }
    checkCase("segment grazing wall is rejected") {
        val gg=g(listOf(n("X",8.0,2.0)),emptyList()); val ss=svg(gg,1,wall(3,2,2,2),rect(0,0,10,10)); val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,ss,transform)))
        check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,1.0,2.0),"L_X","any")==null)
    }
    checkCase("calibrated nonzero viewBox rotation and scale") {
        val gg=g(listOf(n("X",98.0,202.0)),emptyList()); val ss=svg(gg,1,wall(20,20,1,1),rect(10,10,10,10),"10 10 100 100"); val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,ss,RouteSvgTransform(100.0,200.0,2.0,90.0))))
        check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,97.0,203.0),"L_X","any")!!.length==0.0)
    }
    checkCase("actual lobby curve uses conservative chord or is explicitly omitted") {
        val gg=g(listOf(n("X",920.0,200.0)),emptyList()); val lobby="""<path d="M 905.68,177.14667 H 1028.08 L 1029.36,181.38667 C 1046.71,242.571 1003.05,303.325 939.52,306.50667 L 935.12,306.58667 H 905.68 Z"/>"""
        val geo=RouteGeometry.fromSvg(gg,listOf(RouteFloorSvg(1,svg(gg,1,wall(50,50,1,1),rect(0,0,10,10)+lobby,"0 0 1122.6667 793.62665"),transform)))
        check(geo.omittedCurvedRegions+geo.approximatedCurvedRegions==1); println("  lobby chord=${geo.approximatedCurvedRegions}, omitted=${geo.omittedCurvedRegions}")
        if(geo.approximatedCurvedRegions==1) check(RoutePlanner(places(gg),geometry=geo).findRoute(gg,start(gg,925.0,205.0),"L_X","any")!=null)
    }
    val disconnected=g(listOf(n("S",0.0,0.0),n("T1",1.0,0.0,1,"stair"),n("E1",2.0,0.0,1,"elev"),
        n("T2",1.0,0.0,2,"stair"),n("E2",2.0,0.0,2,"elev"),n("G",3.0,0.0,2)),
        listOf(RouteEdge("S","T1",1.0,"walk"),RouteEdge("S","E1",2.0,"walk"),
            RouteEdge("T2","G",2.0,"walk"),RouteEdge("E2","G",1.0,"walk")),true)
    val cross=listOf(RouteEdge("T1","T2",5.0,"stair"),RouteEdge("E1","E2",2.0,"elev"))
    val dsGraph=disconnected.copy(edges=disconnected.edges+cross)
    val destinations=places(dsGraph)
    val p=RoutePlanner(destinations,true)
    checkCase("building graph without cross-floor links stays disconnected") {
        check(RoutePlanner(destinations,true).findRoute(disconnected,start(disconnected,0.0,0.0),"L_G","any")==null)
    }
    fun crossRoute(mode:String)=p.findRoute(dsGraph,start(dsGraph,0.0,0.0),"L_G",mode)!!
    checkCase("cross-floor any selects minimum 5") { val r=crossRoute("any"); check(r.length==5.0 && r.floors==listOf(1,2) && r.transitions==listOf(RouteTransition("E1","E2","elev"))) }
    checkCase("cross-floor stair selects only stairs") { val r=crossRoute("stair"); check(r.length==8.0 && r.transitions.single().kind=="stair") }
    checkCase("cross-floor elev selects only elevator") { check(crossRoute("elev").length==5.0 && crossRoute("elev").transitions.single().kind=="elev") }
    checkCase("draft requires explicit opt in") { rejects { RoutePlanner(destinations).findRoute(dsGraph,start(dsGraph,0.0,0.0),"L_G","any") } }
    checkCase("building graph rejects destination version mismatch") { rejects { RoutePlanner(destinations.copy(mapVersion="old"),true).findRoute(dsGraph,start(dsGraph,0.0,0.0),"L_G","any") } }
    checkCase("building graph rejects walk cross-floor link") { rejects { validateRouteGraph(dsGraph.copy(edges=dsGraph.edges+RouteEdge("S","G",3.0,"walk"))) } }
    checkCase("building graph rejects duplicate edge") { rejects { validateRouteGraph(dsGraph.copy(edges=dsGraph.edges+cross.first())) } }
    checkCase("building graph rejects duplicate node ID") { rejects { validateRouteGraph(dsGraph.copy(nodes=dsGraph.nodes+dsGraph.nodes.first())) } }
    // Facility pairing/type and source-floor version checks belong to the map builder.
    checkCase("validator rejects fabricated node") { val r=crossRoute("any"); check(!RouteValidator.isValid(dsGraph,r.copy(path=r.path.map{if(it.id=="E1") it.copy(x=99.0) else it}),"S","G","any")) }
    checkCase("validator rejects wrong cost") { val r=crossRoute("any"); check(!RouteValidator.isValid(dsGraph,r.copy(length=42.0),"S","G","any")) }
    checkCase("validator rejects missing transitions") { val r=crossRoute("any"); check(!RouteValidator.isValid(dsGraph,r.copy(transitions=emptyList()),"S","G","any")) }
    checkCase("validator rejects disallowed mode") { val r=crossRoute("any"); check(!RouteValidator.isValid(dsGraph,r.copy(mode="stair"),"S","G","stair")) }
    println("Synthetic: $count named checks PASS")
}

// The Python runner exports ONE map-team building bundle and supplies every floor SVG.
// --floors selects queries only; it never removes nodes, edges or destinations from the graph.
private fun real(args:Array<String>) {
    require(args.size>=4 && (args.size-2)%2==0)
    val rows=File(args[0]).readLines().map { it.split('\t') }
    val m=rows.single{it[0]=="G"}; val dm=rows.single{it[0]=="C"}
    val g=RouteGraph(m[1],m[2],m[3],rows.filter{it[0]=="N"}.map{n(it[1],it[2].toDouble(),it[3].toDouble(),it[4].toInt(),it[5])},rows.filter{it[0]=="E"}.map{RouteEdge(it[1],it[2],it[3].toDouble(),it[4])},m[4],m[5])
    val destinations=RouteDestinations(dm[1],dm[2],rows.filter{it[0]=="D"}.map{RouteLocation(it[1],it[2],it[3].toInt(),it[4],it[5])})
    val selected=args[1].split(',').map{it.toInt()}.toSet()
    val svgs=(2 until args.size step 2).map { RouteFloorSvg(args[it].toInt(),File(args[it+1]).readText()) }
    val groups=g.nodes.groupBy{it.floor}
    require(selected.isNotEmpty() && selected.all{it in groups}) { "Unknown test floor" }
    val geom=RouteGeometry.fromSvg(g,svgs)
    val p=RoutePlanner(destinations,true,geom)
    val nodes=g.nodes.associateBy{it.id}
    val coordinates=g.nodes.groupBy{Triple(it.floor,it.x,it.z)}
    val clearNodes=g.nodes.filter{geom.clear(it,it)}.map{it.id}.toSet()
    val legalEdges=g.edges.filter { e ->
        val a=nodes.getValue(e.a); val b=nodes.getValue(e.b)
        a.id in clearNodes && b.id in clearNodes && (a.floor!=b.floor || geom.clear(a,b))
    }
    val edges=legalEdges.associateBy{setOf(it.a,it.b)}
    var reachable=0; var unreachable=0; var invalid=0; var ambiguous=0; var direct=0; var door=0; var noMatch=0
    // Independent Dijkstra over the wall-filtered input graph. Geometry predicates are shared,
    // not an independent survey or independent proof of SVG correctness.
    fun oracle(goal:String,mode:String):Map<String,Double> {
        val dist=g.nodes.associate{it.id to Double.POSITIVE_INFINITY}.toMutableMap()
        val remaining=dist.keys.toMutableSet(); dist[goal]=0.0
        while(remaining.isNotEmpty()) {
            val u=remaining.minByOrNull{dist.getValue(it)}!!
            val du=dist.getValue(u); if(!du.isFinite()) break
            remaining.remove(u)
            for(e in legalEdges) {
                if(mode=="stair" && e.kind=="elev" || mode=="elev" && e.kind=="stair") continue
                val v=when(u){e.a->e.b; e.b->e.a; else->continue}
                if(v in remaining) dist[v]=minOf(dist.getValue(v),du+e.w)
            }
        }
        return dist
    }
    fun verify(result:RouteSearchResult,source:RouteNode,goal:RouteLocation,mode:String,cost:Double,kind:RouteMatchKind) {
        if(!cost.isFinite()) {
            check(result==RouteSearchResult.NoRoute) { "Expected unreachable ${source.id} -> ${goal.id}, got $result" }
            unreachable++; return
        }
        val success=result as? RouteSearchResult.Success ?: error("Expected route ${source.id} -> ${goal.id} ($mode), got $result")
        val r=success.route
        check(success.matchKind==kind && r.path.first()==source && r.path.last().id==goal.nodeId)
        check(r.path.zipWithNext().all{(a,b)->edges.containsKey(setOf(a.id,b.id))})
        check(abs(r.length-cost)<=1e-8*maxOf(1.0,abs(cost)))
        check(RouteValidator.isValid(g,r,source.id,goal.nodeId,mode))
        reachable++
    }
    fun verifyExact(source:RouteNode,goal:RouteLocation,mode:String,expected:Map<String,Double>) {
        val result=p.findRouteDetailed(g,start(g,source.x,source.z,source.floor),goal.id,mode)
        if(coordinates.getValue(Triple(source.floor,source.x,source.z)).size>1) {
            check(result==RouteSearchResult.PositionFailure(RoutePositionError.AMBIGUOUS_NODE)); ambiguous++
        } else if(source.id !in clearNodes) {
            check(result==RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA)); invalid++
        } else verify(result,source,goal,mode,expected.getValue(source.id),RouteMatchKind.EXACT)
    }
    val goals=destinations.locations.groupBy{it.floor}.mapValues{it.value.first()}
    for(floor in selected.sorted()) {
        val floorNodes=groups.getValue(floor)
        val goal=goals.getValue(floor)
        for(mode in listOf("any","stair","elev")) {
            val expected=oracle(goal.nodeId,mode)
            for(node in floorNodes) verifyExact(node,goal,mode,expected)
        }
        val expected=oracle(goal.nodeId,"any")
        for(node in floorNodes) {
            val off=RoutePosition(node.x+0.1,node.z+0.1,node.floor)
            val result=p.findRouteDetailed(g,start(g,off.x,off.z,off.floor),goal.id,"any")
            val exact=coordinates[Triple(off.floor,off.x,off.z)].orEmpty()
            when {
                exact.size>1 -> { check(result==RouteSearchResult.PositionFailure(RoutePositionError.AMBIGUOUS_NODE)); ambiguous++ }
                exact.size==1 -> {
                    val source=exact.single()
                    if(source.id !in clearNodes) { check(result==RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA)); invalid++ }
                    else verify(result,source,goal,"any",expected.getValue(source.id),RouteMatchKind.EXACT)
                }
                !geom.validPosition(off) -> { check(result==RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA)); invalid++ }
                else -> {
                    val matched=geom.match(off,g.nodes)
                    val fallback=if(matched==null) geom.matchRoomDoor(off,g.nodes) else null
                    val source=matched ?: fallback
                    if(source==null) { check(result==RouteSearchResult.PositionFailure(RoutePositionError.NO_SAFE_MATCH)); noMatch++ }
                    else {
                        check(source.floor==floor)
                        val kind=if(matched!=null) RouteMatchKind.DIRECT else RouteMatchKind.ROOM_DOOR
                        if(matched!=null) direct++ else door++
                        verify(result,source,goal,"any",expected.getValue(source.id),kind)
                    }
                }
            }
        }
        // Sample cross-floor queries; expected reachability is read from the real graph,
        // including any future map-team verified cross-floor edges.
        val source=floorNodes.first()
        for(other in selected.sorted().filter{it!=floor}) {
            val dest=goals.getValue(other)
            for(mode in listOf("any","stair","elev")) verifyExact(source,dest,mode,oracle(dest.nodeId,mode))
        }
        println("Real floor $floor: ${floorNodes.size} exact starts x 3 modes; ${floorNodes.size} off-node diagnostics")
    }
    println("Building bundle: floors=${groups.size}, nodes=${g.nodes.size}, edges=${g.edges.size}, geometry-accepted=${legalEdges.size}, geometry-rejected=${g.edges.size-legalEdges.size}, oracle reachable=$reachable, expected unreachable=$unreachable, invalid=$invalid, ambiguous=$ambiguous, direct off-node=$direct, room-door off-node=$door, no safe match=$noMatch, conservative curves=${geom.approximatedCurvedRegions}, omitted curves=${geom.omittedCurvedRegions}")
}
fun main(args:Array<String>) { synthetic(); if(args.isNotEmpty()) real(args) }
