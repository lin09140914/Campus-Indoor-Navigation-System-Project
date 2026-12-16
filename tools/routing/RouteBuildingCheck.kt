package com.example.campusindoornavigation.routing

import java.io.File
import java.util.PriorityQueue
import kotlin.math.abs

private data class Fixture(val graph:RouteGraph,val places:RouteDestinations)
private fun readFixture(file:File):Fixture {
    val rows=file.readLines().map { it.split('\t') }
    val m=rows.single{it[0]=="G"}; val d=rows.single{it[0]=="C"}
    val graph=RouteGraph(m[1],m[2],m[3],rows.filter{it[0]=="N"}.map{RouteNode(it[1],it[2].toDouble(),it[3].toDouble(),it[4].toInt(),it[5])},rows.filter{it[0]=="E"}.map{RouteEdge(it[1],it[2],it[3].toDouble(),it[4])},m[4],m[5])
    return Fixture(graph,RouteDestinations(d[1],d[2],rows.filter{it[0]=="D"}.map{RouteLocation(it[1],it[2],it[3].toInt(),it[4],it[5])}))
}
private fun start(g:RouteGraph,x:Double,z:Double,floor:Int)=RouteStart(g.buildingId,g.mapVersion,g.coordinateSystemId,RoutePosition(x,z,floor),0.9,"2026-12-09T00:00:00Z")
private fun permits(mode:String,kind:String)=!(mode=="stair"&&kind=="elev"||mode=="elev"&&kind=="stair")
private fun oracle(g:RouteGraph,source:String,mode:String,geom:RouteGeometry?):Map<String,Double>{
    val nodes=g.nodes.associateBy{it.id}
    val adj=nodes.keys.associateWith{mutableListOf<Pair<String,Double>>()}
    for(e in g.edges){
        if(!permits(mode,e.kind))continue
        val a=nodes.getValue(e.a);val b=nodes.getValue(e.b)
        if(geom!=null&&(!geom.clear(a,a)||!geom.clear(b,b)||a.floor==b.floor&&!geom.clear(a,b)))continue
        adj.getValue(e.a).add(e.b to e.w);adj.getValue(e.b).add(e.a to e.w)
    }
    val d=mutableMapOf(source to 0.0)
    val q=PriorityQueue(compareBy<Pair<String,Double>>{it.second});q.add(source to 0.0)
    while(q.isNotEmpty()){
        val (u,du)=q.remove();if(d[u]!=du)continue
        for((v,w) in adj.getValue(u)){val cost=du+w;if(cost<(d[v]?:Double.POSITIVE_INFINITY)){d[v]=cost;q.add(v to cost)}}
    }
    return d
}
private fun building(dir:File,hypothetical:Boolean,withGeometry:Boolean){
    val (g,d)=readFixture(File(dir,"fixture.tsv"))
    val geom=if(withGeometry) RouteGeometry.fromSvg(g,(1..5).map{RouteFloorSvg(it,File(dir,"svg/floor-$it.svg").readText())}) else null
    val planner=RoutePlanner(d,true,geom)
    val nodes=g.nodes.associateBy{it.id}
    var checked=0;var reachable=0;var unreachable=0
    for(mode in listOf("any","stair","elev"))for(from in 1..5){
        val source=g.nodes.first{it.floor==from}
        val cost=oracle(g,source.id,mode,geom)
        for(to in 1..5){
            if(from==to)continue
            val target=d.locations.first{it.floor==to}
            val result=planner.findRoute(g,start(g,source.x,source.z,source.floor),target.id,mode)
            val expected=cost[target.nodeId]
            if(expected==null){check(result==null){"Unexpected route: $from->$to $mode"};unreachable++}
            else{
                val route=checkNotNull(result){"Unexpected null: $from->$to $mode"}
                check(abs(route.length-expected)<=1e-8*maxOf(1.0,abs(expected))) {"Wrong cost: $from->$to $mode"}
                check(RouteValidator.isValid(g,route,source.id,target.nodeId,mode))
                if(geom!=null)check(route.path.zipWithNext().all{(a,b)->a.floor!=b.floor||geom.clear(a,b)})
                reachable++
            }
            if(from==5||to==5)check(result==null){"RF unexpectedly connected"}
            if(!hypothetical)check(result==null){"Official bundle unexpectedly has a cross-floor route"}
            if(hypothetical&&from<5&&to<5)check(result!=null){"Expected hypothetical route $from->$to ($mode)"}
            checked++
        }
    }
    println("PASS ${dir.name}, geometry=$withGeometry: $checked A*/Dijkstra comparisons, reachable=$reachable, unreachable=$unreachable")
}
private fun matching(){
    val nodes=listOf(RouteNode("D",8.0,1.0,1,"door"),RouteNode("OTHER",6.0,1.0,1,"door"),RouteNode("G",9.0,1.0,1,"walk"))
    val g=RouteGraph("test","v1","test_LOCAL_PENDING",nodes,emptyList(),"svg-unit","draft")
    val d=RouteDestinations("test","v1",nodes.map{RouteLocation("L_${it.id}",it.id,1,it.id,"room")})
    val svg="""<svg xmlns="http://www.w3.org/2000/svg" data-building-id="test" data-map-version="v1" data-floor="1" viewBox="0 0 20 20">
    <g id="walls"><rect x="4" y="0" width="1" height="3"/></g>
    <g id="rooms"><g data-room-id="R"><rect x="0" y="0" width="10" height="10"/></g><g data-room-id="OTHER"><rect x="5.5" y="0" width="1" height="2"/></g></g>
    <g id="corridors"/><g id="stairs"/><g id="elevators"/>
    <g id="doors"><g data-room-id="R" data-opening-axis="0" data-opening-fixed="1" data-opening-min="7.5" data-opening-max="8.5"/><g data-room-id="OTHER" data-opening-axis="0" data-opening-fixed="1" data-opening-min="5.5" data-opening-max="6.5"/></g></svg>"""
    val geometry=RouteGeometry.fromSvg(g,listOf(RouteFloorSvg(1,svg)))
    val p=RoutePlanner(d,true,geometry)
    fun query(x:Double,z:Double,goal:String="D")=p.findRouteDetailed(g,start(g,x,z,1),"L_$goal","any")
    val snapped=query(1.0,1.0) as RouteSearchResult.Success
    check(snapped.matchKind==RouteMatchKind.ROOM_DOOR&&snapped.route.path.single().id=="D")
    check(query(4.5,1.0)==RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA))
    check(query(11.0,1.0)==RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA))
    check(query(1.0,1.0,"G")==RouteSearchResult.NoRoute)
    check((query(8.0,1.0) as RouteSearchResult.Success).matchKind==RouteMatchKind.EXACT)
    check((query(7.9,1.0) as RouteSearchResult.Success).matchKind==RouteMatchKind.DIRECT)
    check(p.findRoute(g,start(g,4.5,1.0,1),"L_D","any")==null)
    println("PASS 7 matching/error/legacy checks, including exclusion of nearer unrelated room door")
}
fun main(args:Array<String>){
    matching()
    if(args.size==2){
        for(i in args.indices)building(File(args[i]),i==1,false)
        for(i in args.indices)building(File(args[i]),i==1,true)
    } else check(args.isEmpty())
}
