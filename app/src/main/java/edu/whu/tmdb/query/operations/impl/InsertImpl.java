package edu.whu.tmdb.query.operations.impl;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import edu.whu.tmdb.query.Transaction;
import edu.whu.tmdb.query.operations.Insert;
import edu.whu.tmdb.query.operations.Exception.ErrorList;
import edu.whu.tmdb.query.operations.Exception.TMDBException;
import edu.whu.tmdb.query.operations.utils.MemConnect;
import edu.whu.tmdb.query.operations.utils.SelectResult;
import edu.whu.tmdb.storage.memory.MemManager;
import edu.whu.tmdb.storage.memory.Tuple;
import edu.whu.tmdb.storage.memory.TupleList;
import edu.whu.tmdb.storage.memory.SystemTable.BiPointerTableItem;
import edu.whu.tmdb.storage.memory.SystemTable.DeputyRuleTableItem;
import edu.whu.tmdb.storage.memory.SystemTable.DeputyTableItem;
import edu.whu.tmdb.storage.memory.SystemTable.ObjectTableItem;
import edu.whu.tmdb.storage.memory.SystemTable.SwitchingTableItem;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.SelectBody;

public class InsertImpl implements Insert {
    private MemConnect memConnect;

    ArrayList<Integer> tupleIdList = new ArrayList<>();

    public InsertImpl() {
        this.memConnect = MemConnect.getInstance(MemManager.getInstance());
    }

    @Override
    public ArrayList<Integer> insert(Statement stmt) throws TMDBException, IOException {
        net.sf.jsqlparser.statement.insert.Insert insertStmt = (net.sf.jsqlparser.statement.insert.Insert) stmt;
        Table table = insertStmt.getTable();        // 解析insert对应的表
        List<String> attrNames = new ArrayList<>(); // 解析插入的字段名
        if (insertStmt.getColumns() == null){
            attrNames = memConnect.getColumns(table.getName());
        }
        else{
            int insertColSize = insertStmt.getColumns().size();
            for (int i = 0; i < insertColSize; i++) {
                attrNames.add(insertStmt.getColumns().get(i).getColumnName());
            }
        }

        // 对应含有子查询的插入语句
        SelectImpl select = new SelectImpl();
        SelectResult selectResult = select.select(insertStmt.getSelect());

        // tuplelist存储需要插入的tuple部分
        TupleList tupleList = selectResult.getTpl();

        int classId = memConnect.getClassId(table.getName());
        int attrNum = memConnect.getClassAttrnum(classId);
        int[] attrIdList = memConnect.getAttridList(classId, attrNames);

        // 逐条插入源类，同时记录源元组 ID 用于显式 INTO 处理
        ArrayList<Integer> sourceTupleIds = new ArrayList<>();
        for (Tuple tuple : tupleList.tuplelist) {
            if (tuple.tuple.length != attrNames.size()){
                throw new TMDBException(/*"Insert error: columns size doesn't match tuple size"*/);
            }
            int sid = insertOne(classId, attrNames, tuple, attrNum, attrIdList);
            tupleIdList.add(sid);
            sourceTupleIds.add(sid);
        }

        // 处理显式 INTO deputyClass（用户手动指定元组放入哪个代理类）
        Table deputyTable = insertStmt.getDeputyTable();
        if (deputyTable != null) {
            int deputyClassId = memConnect.getClassId(deputyTable.getName());

            // 校验1：代理类必须是该源类的非严格代理类
            String deputyRule = deputyquery(classId, deputyClassId);
            if (deputyRule.isEmpty()) {
                throw new TMDBException(ErrorList.DEPUTY_NOT_FOUND_FOR_CLASS,
                    deputyTable.getName());
            }
            if (!"nonstrict_selectdeputy".equals(deputyRule)) {
                throw new TMDBException(ErrorList.INTO_NOT_ALLOWED_FOR_STRICT_DEPUTY,
                    deputyTable.getName());
            }

            List<String> deputyAllColumns = memConnect.getColumns(deputyTable.getName());

            for (int i = 0; i < tupleList.tuplelist.size(); i++) {
                int sourceTupleId = sourceTupleIds.get(i);
                Tuple sourceTuple = tupleList.tuplelist.get(i);

                // 构建源属性 → 代理属性映射，提取代理类所需的值
                HashMap<String, String> attrNameHashMap = getAttrNameHashMap(classId, deputyClassId, attrNames);
                List<String> depCols = getDeputyColumns(attrNameHashMap, attrNames);
                Tuple deputyTuple = getDeputyTuple(attrNameHashMap, sourceTuple, attrNames);

                // 插入代理类
                int deputyObjectId = executeOne(deputyClassId, depCols, deputyTuple);

                // 建立双向指针
                MemConnect.getBiPointerTableList().add(
                    new BiPointerTableItem(classId, sourceTupleId, deputyClassId, deputyObjectId));
            }
        }

        return tupleIdList;
    }

    /**
     * @param tableName 表名/类名
     * @param columns 表/类所具有的属性列表
     * @param tupleList 要插入的元组列表
     */
    public void execute(String tableName, List<String> columns, TupleList tupleList) throws TMDBException, IOException {
        int classId = memConnect.getClassId(tableName);         // 类id
        int attrNum = memConnect.getClassAttrnum(tableName);    // 属性的数量
        int[] attrIdList = memConnect.getAttridList(classId, columns);
        int len = tupleList.tuplelist.size();// 插入的属性对应的attrid列表
        for (Tuple tuple : tupleList.tuplelist) {
            if (tuple.tuple.length != columns.size()){
                throw new TMDBException(/*"Insert error: columns size doesn't match tuple size"*/);
            }
            tupleIdList.add(insertOne(classId, columns, tuple, attrNum, attrIdList));
        }
    }

    /**
     * @param classId 表/类id
     * @param columns 表/类所具有的属性列表
     * @param tupleList 要插入的元组列表
     */
    public void execute(int classId, List<String> columns, TupleList tupleList) throws TMDBException, IOException {
        int attrNum = memConnect.getClassAttrnum(classId);
        int[] attrIdList = memConnect.getAttridList(classId, columns);
        for (Tuple tuple : tupleList.tuplelist) {
            if (tuple.tuple.length != columns.size()){
                throw new TMDBException(/*"Insert error: columns size doesn't match tuple size"*/);
            }
            tupleIdList.add(insertOne(classId, columns, tuple, attrNum, attrIdList));
        }
    }

    /**
     * @param classId 要插入的类id
     * @param columns 要插入类的属性名列表
     * @param tuple 要insert的元组tuple
     * @return 新插入元组的tuple id
     */
    public int executeOne(int classId, List<String> columns, Tuple tuple) throws TMDBException, IOException {
        int attrNum = memConnect.getClassAttrnum(classId);
        int[] attridList = memConnect.getAttridList(classId, columns);

        if (tuple.tuple.length != columns.size()){
            throw new TMDBException(/*"Insert error: columns size doesn't match tuple size"*/);
        }
        int tupleId = insertOne(classId, columns, tuple, attrNum, attridList);
        tupleIdList.add(tupleId);
        return tupleId;
    }

    public String deputyquery(int classid,int deputyid)
    {
        for(SwitchingTableItem switchingTableItem : MemConnect.getSwitchingTableList())
        {
            if(switchingTableItem.oriId ==classid && switchingTableItem.deputyId == deputyid )
                return switchingTableItem.rule;
        }
        return "";

    }

    public int repeattuple(int classid,Tuple checktuple)
    {     int num = 0;int tuplelen = checktuple.tupleSize;
            TupleList classtuplelisty = memConnect.getTupleList(classid);
            int  flag = 1;
            for(Tuple temptuple : classtuplelisty.tuplelist )
            {
                flag = 1 ;
                for(int i=0;i<tuplelen;i++)
                {
                    if(!temptuple.tuple[i].equals(checktuple.tuple[i]))
                    {
                        flag = 0;
                        break;
                    }
                }
                if(flag == 1)
                    num++;

            }
        return num;
    }

    public static String getdeputyrule(int deputyclassid, int index) {
        for(DeputyTableItem tempitem : MemConnect.getDeputyTableList())
        {
            if(tempitem.deputyid == deputyclassid)
                for(DeputyRuleTableItem tempruleitem : MemConnect.getDeputyRuleTableList())
                {
                    if(tempruleitem.ruleid == tempitem.ruleid)
                    return tempruleitem.deputyrule[index];
                }
        }
        return "";
    }

    public TupleList except2(TupleList ltpl, TupleList rtpl) {
        TupleList tupleList=new TupleList();
        List<Tuple> set=new ArrayList<>();
        for(Tuple tuple:ltpl.tuplelist){
            set.add(tuple);
        }
        //如果2中含有tuple，则在结果集合中移除
        int len = set.size();
        for(Tuple tuple:rtpl.tuplelist){
            for(int i = 0;i<len;i++)
            {
                if(tuple.equals(set.get(i)))
                {
                    set.remove(i);len--;
                    break;
                }
            }

        }
        tupleList.tuplelist=set;
        tupleList.tuplenum=set.size();

        return tupleList;
    }

    public TupleList except(TupleList ltpl, TupleList rtpl) {
        TupleList tupleList=new TupleList();
        List<Tuple> set=new ArrayList<>();
        for(Tuple tuple:ltpl.tuplelist){
            set.add(tuple);
        }
        //如果2中含有tuple，则在结果集合中移除
        int len = set.size();
        for(Tuple tuple:rtpl.tuplelist){
            for(int i = 0;i<len;i++)
            {
                if(Arrays.toString(tuple.tuple).equals(Arrays.toString(set.get(i).tuple)))
                {
                    len --; set.remove(i);break;
                }
            }

        }
        tupleList.tuplelist=set;
        tupleList.tuplenum=set.size();

        return tupleList;
    }

    public String getDeputyAttr(int classid, int deputyid) {
        for(SwitchingTableItem switchingTableItem : MemConnect.getSwitchingTableList()) {
            if(switchingTableItem.oriId ==classid && switchingTableItem.deputyId == deputyid )
                return switchingTableItem.oriAttr;
        }
        return "";
    }

    /**
     * @param classId 插入表/类对应的id
     * @param columns 表/类所具有的属性名列表（来自insert语句）
     * @param tuple 要插入的元组
     * @param attrNum 元组包含的属性数量（系统表中获取）
     * @param attrId 插入属性对应的attrId列表（根据insert的属性名，系统表中获取）
     * @return 新插入属性的tuple id
     */
    private Integer insertOne(int classId, List<String> columns, Tuple tuple, int attrNum, int[] attrId) throws TMDBException, IOException {
        // 1.直接在对应类中插入tuple
        // 1.1 获取新插入元组的id
        int tupleid = MemConnect.getObjectTable().maxTupleId++;

        // 1.2 将tuple转换为可插入的形式
        Object[] temp = new Object[attrNum];
        for (int i = 0; i < attrId.length; i++) {
            temp[attrId[i]] = tuple.tuple[i];
        }
        tuple.setTuple(tuple.tuple.length, tupleid, classId,tuple.tupleIds, temp);
        // 1.3 元组插入操作
        memConnect.InsertTuple(tuple);
        MemConnect.getObjectTableList().add(new ObjectTableItem(classId, tupleid));

        // 2.找到所有的代理类，进行递归插入
        // 2.1 找到源类所有的代理类
        ArrayList<Integer> DeputyIdList = memConnect.getDeputyIdList(classId);

        // 2.2 将元组转换为代理类应有的形式
        if (!DeputyIdList.isEmpty()) {
            for (int deputyClassId : DeputyIdList) {
                // 非严格代理类：跳过自动传播，仅当显式指定 INTO 时才插入
                if (Objects.equals(deputyquery(classId, deputyClassId), "nonstrict_selectdeputy")) {
                    continue;
                }
                String stmt = getdeputyrule(deputyClassId,0);
                Transaction transaction = Transaction.getInstance();    // 创建一个事务实例
                SelectResult selectResult = null;
                String deputyname = memConnect.getClassName(deputyClassId);
                if(Objects.equals(deputyquery(classId, deputyClassId), "joindeputy")) //处理join代理
                {   
                    try {
                        ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(stmt.getBytes());
                        Statement selectstmt = CCJSqlParserUtil.parse(byteArrayInputStream);
                        TupleList inserttupleList = new TupleList();
                        inserttupleList.addTuple(tuple);
                        selectResult = transaction.joinquery("", -1, selectstmt,inserttupleList);
                    }catch (JSQLParserException e) {

                        System.out.println("syntax error");
                    }
                    TupleList newDeputyTpl = selectResult.getTpl();
                    String [] classNames = selectResult.getClassName();
                    HashSet<String> processedClassNames = new HashSet<>();
                    if (newDeputyTpl.tuplelist.size() != 0) {
                        for (String className : classNames) { //hash表对classid去重
                            if (processedClassNames.contains(className)) {
                                continue;
                            }
                            processedClassNames.add(className);   
                        }
                        for (Tuple inserttuple : newDeputyTpl.tuplelist) {
                            int inserttupleid = executeOne(deputyClassId, memConnect.getColumns(deputyname), inserttuple);
                            // 创建 BiPointerTableItem 对象并设置相关
                            Map<String, Integer> classTupleMap = new HashMap<>();
                            for (int j = 0; j < classNames.length; j++) {
                            classTupleMap.put(classNames[j], inserttuple.tupleIds[j]);
                            }
                            for(String className : processedClassNames){
                                int originId = memConnect.getClassId(className);
                                BiPointerTableItem biPointerItem = new BiPointerTableItem(originId, classTupleMap.get(className), deputyClassId, inserttupleid);
                                // 使用 MemConnect.getBiPointerTableList().add() 插入 BiPointerTable
                                MemConnect.getBiPointerTableList().add(biPointerItem);
                            }
                        }
                    }
                }
                else if (Objects.equals(deputyquery(classId, deputyClassId), "groupdeputy")) {
                    // 获得分组依据，聚合函数名以及聚合值的索引下标
                    String groupAttr = getDeputyAttr(classId, deputyClassId);
                    int groupAttrIdx = memConnect.getAttrid(classId, groupAttr);
                    Object groupObj = temp[groupAttrIdx];
                    ArrayList<String> funcNames = new ArrayList<>();
                    ArrayList<Integer> pIndexs = new ArrayList<>();
                    for (SwitchingTableItem sti : MemConnect.getSwitchingTableList()) {
                        if(classId == sti.oriId && deputyClassId == sti.deputyId) {
                            if(!Objects.equals(sti.oriAttr, sti.deputyAttr)) { // 聚合列的源列名是不带聚合函数的，代理列名是带聚合函数的
                                funcNames.add(sti.rule);
                                // COUNT(*) 的 oriAttr 为 "*"，不需要具体列索引
                                if ("*".equals(sti.oriAttr)) {
                                    pIndexs.add(-2);
                                } else {
                                    pIndexs.add(memConnect.getAttrid(classId, sti.oriAttr));
                                }
                            }
                        }
                    }

                    // 执行对分组依据的查询（如果有索引，那么效率为log复杂度）
                    try {
                        String groupObjStr = groupObj.toString();
                        if (!groupObjStr.matches("-?\\d+(\\.\\d+)?")) { groupObjStr = "'" + groupObjStr + "'"; }
                        String sql = "select * from " + memConnect.getClassName(classId) + " where " + groupAttr + " = " + groupObjStr + ";";
                        ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(sql.getBytes());
                        Statement selectstmt = CCJSqlParserUtil.parse(byteArrayInputStream);
                        selectResult = transaction.query("", -1, selectstmt);
                    }catch (JSQLParserException e) {
                        System.out.println("syntax error");
                    }
                    TupleList changedList = selectResult.getTpl();

                    // 在这里已经得到了resultMap中的obg, list<tuple>，也就是groupobj和changedlist.tpl，再次对这些进行分组计算
                    SelectImpl selecttemp = new SelectImpl();
                    Tuple t = selecttemp.aggOne(groupObj, changedList, funcNames, pIndexs);

                    // HAVING 检查：聚合后是否仍然满足 HAVING 条件
                    boolean satisfiesHaving = evaluateHaving(deputyClassId, t, deputyname, memConnect);

                    // 插入新的分组（源类中该分组只有 1 条记录）
                    if(changedList.tuplenum == 1) {
                        if (satisfiesHaving) {
                            // 直接插入一条新记录，然后更新双指针表
                            int inserttupleid = executeOne(deputyClassId, memConnect.getColumns(deputyname), t);
                            MemConnect.getBiPointerTableList().add(new BiPointerTableItem(classId, tupleid, deputyClassId, inserttupleid));
                        }
                        // 不满足 HAVING：不插入代理元组
                    }
                    // 已有分组（可能已在代理中，也可能之前被 HAVING 排除）
                    else {
                        // 找到分组依据的代理对象id
                        TupleList oldDeputyTpl = memConnect.getTupleList(deputyClassId);
                        int groupObjDptId = -1;
                        Tuple oldt = null;
                        for(Tuple tempt : oldDeputyTpl.tuplelist) {
                            if(Objects.equals(tempt.tuple[0], groupObj)) {
                                groupObjDptId = tempt.tupleId;
                                oldt = tempt;
                            }
                        }
                        if (oldt != null) {
                            // 分组已在代理类中
                            if (satisfiesHaving) {
                                // 仍满足 HAVING：更新聚合值
                                UpdateImpl updatetemp = new UpdateImpl();
                                updatetemp.updateOne(oldt, t);
                                // 插入双指针表
                                MemConnect.getBiPointerTableList().add(new BiPointerTableItem(classId, tupleid, deputyClassId, groupObjDptId));
                            } else {
                                // 不再满足 HAVING：删除代理元组及其关联
                                // 删除 BiPointer 中所有关联此代理元组的条目
                                java.util.Iterator<BiPointerTableItem> iter = MemConnect.getBiPointerTableList().iterator();
                                while (iter.hasNext()) {
                                    BiPointerTableItem bp = iter.next();
                                    if (bp.deputyobjectid == groupObjDptId) {
                                        iter.remove();
                                    }
                                }
                                // 删除 ObjectTable 条目并标记元组删除
                                memConnect.DeleteTuple(groupObjDptId);
                                java.util.Iterator<ObjectTableItem> oIter = MemConnect.getObjectTableList().iterator();
                                while (oIter.hasNext()) {
                                    if (oIter.next().tupleid == groupObjDptId) {
                                        oIter.remove();
                                    }
                                }
                                // 不添加 BiPointer（代理元组已删除）
                            }
                        } else {
                            // 分组之前不在代理类中（被 HAVING 排除），现在检查是否满足
                            if (satisfiesHaving) {
                                int inserttupleid = executeOne(deputyClassId, memConnect.getColumns(deputyname), t);
                                MemConnect.getBiPointerTableList().add(new BiPointerTableItem(classId, tupleid, deputyClassId, inserttupleid));
                            }
                            // 仍不满足：不插入
                        }
                    }
                }
                else {
                    try {
                            ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(stmt.getBytes());
                            Statement selectstmt = CCJSqlParserUtil.parse(byteArrayInputStream);
    
    
                            selectResult = transaction.query("", -1, selectstmt);
                        }catch (JSQLParserException e) {
    
                            System.out.println("syntax error");
                        }
    
                    TupleList oldDeputyTpl = memConnect.getTupleList(deputyClassId);
                    TupleList queryTpl = selectResult.getTpl();
                    TupleList insertTpl = new TupleList();
                    insertTpl = except2(queryTpl, oldDeputyTpl);
                    if (insertTpl.tuplelist.size() != 0) {
                        for (Tuple inserttuple : insertTpl.tuplelist) {
                            int inserttupleid = executeOne(deputyClassId, memConnect.getColumns(deputyname), inserttuple);
                            MemConnect.getBiPointerTableList().add(new BiPointerTableItem(classId, tupleid, deputyClassId, inserttupleid));
                        }
                    }
                }
                

            }

        }
        return tupleid;
    }

    /**
     * 评估单个聚合元组是否满足 HAVING 条件。
     * @return true 如果满足 HAVING（或无 HAVING），false 如果不满足
     */
    public static boolean evaluateHaving(int deputyClassId, Tuple aggregatedTuple,
                                          String deputyClassName, MemConnect memConnect) {
        String stmt = getdeputyrule(deputyClassId, 0);
        try {
            ByteArrayInputStream bais = new ByteArrayInputStream(stmt.getBytes());
            Statement stmtObj = CCJSqlParserUtil.parse(bais);
            if (stmtObj instanceof Select) {
                SelectBody body = ((Select) stmtObj).getSelectBody();
                if (body instanceof PlainSelect) {
                    PlainSelect ps = (PlainSelect) body;
                    if (ps.getHaving() != null) {
                        // 构建临时 SelectResult：attrname 使用 SELECT 表达式的原始文本
                        int colCount = ps.getSelectItems().size();
                        SelectResult tempResult = new SelectResult(colCount);
                        for (int i = 0; i < colCount; i++) {
                            net.sf.jsqlparser.statement.select.SelectItem si = ps.getSelectItems().get(i);
                            String exprText;
                            if (si instanceof net.sf.jsqlparser.statement.select.SelectExpressionItem) {
                                exprText = ((net.sf.jsqlparser.statement.select.SelectExpressionItem) si)
                                        .getExpression().toString();
                            } else {
                                exprText = si.toString();
                            }
                            tempResult.getAttrname()[i] = exprText;
                            tempResult.getAlias()[i] = exprText;
                            tempResult.getType()[i] = "";
                            tempResult.getClassName()[i] = deputyClassName;
                        }
                        TupleList tpl = new TupleList();
                        tpl.addTuple(aggregatedTuple);
                        tempResult.setTpl(tpl);
                        // 用 Where 评估 HAVING 表达式
                        Where havingFilter = new Where();
                        SelectResult filtered = havingFilter.execute(ps.getHaving(), tempResult);
                        return filtered.getTpl().tuplelist.size() > 0;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("evaluateHaving error: " + e.getMessage());
        }
        return true; // 无 HAVING 或解析失败时默认满足
    }

    /**
     * 获取源类属性列表->代理类属性列表的哈希映射列表（注：可能有的源类属性不在代理类中）
     * @param originClassId 源类的class id
     * @param deputyClassId 代理类的class id
     * @param originColumns 源类属性名列表
     * @return 源类属性列表->代理类属性列表的哈希映射列表
     */
    private HashMap<String, String> getAttrNameHashMap(int originClassId, int deputyClassId, List<String> originColumns) {
        HashMap<String, String> attrNameHashMap = new HashMap<>();
        for (SwitchingTableItem switchingTableItem : MemConnect.getSwitchingTableList()) {
            if (switchingTableItem.oriId != originClassId || switchingTableItem.deputyId != deputyClassId) {
                continue;
            }

            for (String originColumn : originColumns) {
                if (switchingTableItem.oriAttr.equals(originColumn)) {
                    attrNameHashMap.put(originColumn, switchingTableItem.deputyAttr);
                }
            }
        }
        return attrNameHashMap;
    }

    /**
     * 给定源类属性名列表，获取其代理类对应属性名列表（注：源类中有的属性可能不在代理类中）
     * @param attrNameHashMap 源类属性名->代理类属性名的哈希表
     * @param originColumns 源类属性名列表
     * @return 代理类属性名列表（注：源类中有的属性可能不在代理类中）
     */
    private List<String> getDeputyColumns(HashMap<String, String> attrNameHashMap, List<String> originColumns) {
        List<String> deputyColumns = new ArrayList<>();
        for (String originColumn : originColumns) {
            if (attrNameHashMap.containsKey(originColumn)){
                deputyColumns.add(attrNameHashMap.get(originColumn));
            }
        }
        return deputyColumns;
    }

    /**
     * 将插入源类的元组转换为插入代理类的元组
     * @param attrNameHashMap 源类属性名->代理类属性名的哈希表
     * @param originTuple 插入源类中的tuple
     * @param originColumns 源类属性名列表
     * @return 能够插入代理类的tuple
     */
    private Tuple getDeputyTuple(HashMap<String, String> attrNameHashMap, Tuple originTuple, List<String> originColumns) {
        Tuple deputyTuple = new Tuple();
        Object[] temp = new Object[attrNameHashMap.size()];
        int i = 0;
        for(String originColumn : originColumns){
            if (attrNameHashMap.containsKey(originColumn)){
                temp[i] = originTuple.tuple[originColumns.indexOf(originColumn)];
                i++;
            }
        }
        
        deputyTuple.tuple = temp;

        return deputyTuple;
    }
}
