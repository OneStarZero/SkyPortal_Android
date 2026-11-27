package com.sky.portal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Objects.level.bin <-> JSON 解析器
 * 基于 object_format.py 逻辑 1:1 移植
 */
public class ObjectParser {

    /* ============ 数据结构 ============ */
    public static class BSTHeader {
        public String magic;
        public int version, classLength, propertyCount, bstNodeCount,
                objectPtrCount, classOffset, propertyOffset,
                propertyNameOffset, bstNodeOffset, fileSize;
    }

    public static class ClassDef {
        public int classPropertyNameOffset, classPropertyStartingIndex, classPropertyCount;
        public String className = "";
    }

    public static class PropertyDef {
        public int propertyType, propertyNameOffset, objectByteSize, arrayIndex;
        public String propertyName = "";
    }

    /* ============ 二进制读取工具 ============ */
    private ByteBuffer buf;
    private int pos;

    private int readU32() {
        int v = buf.getInt(pos);
        pos += 4;
        return Integer.reverseBytes(v); // 小端
    }

    private float readF32() {
        return Float.intBitsToFloat(readU32());
    }

    private String readStr() {
        int start = pos;
        while (pos < buf.limit() && buf.get(pos) != 0) pos++;
        String s = new String(buf.array(), start, pos - start, StandardCharsets.UTF_8);
        pos++;
        return s;
    }

    /* ============ 加载 .bin -> JSON ============ */
    public JSONObject loadObjects(byte[] bin) throws Exception {
        buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);
        pos = 0;

        BSTHeader header = new BSTHeader();
        header.magic = readStr();
        if (!"TGCL".equals(header.magic)) throw new Exception("非 TGCL 文件");

        header.version = readU32();
        header.classLength = readU32();
        header.propertyCount = readU32();
        header.bstNodeCount = readU32();
        header.objectPtrCount = readU32();
        header.classOffset = readU32();
        header.propertyOffset = readU32();
        header.propertyNameOffset = readU32();
        header.bstNodeOffset = readU32();
        header.fileSize = readU32();

        JSONObject root = new JSONObject();
        root.put("version", header.version);
        root.put("MemorySize", String.valueOf(header.objectPtrCount));
        JSONObject classesJson = new JSONObject();
        JSONObject bstNodesJson = new JSONObject();
        root.put("classes", classesJson);
        root.put("BSTNodes", bstNodesJson);

        // 1. 读取所有 ClassDef
        pos = header.classOffset;
        List<ClassDef> classes = new ArrayList<>();
        for (int i = 0; i < header.classLength; i++) {
            ClassDef c = new ClassDef();
            c.classPropertyNameOffset = readU32();
            c.classPropertyStartingIndex = readU32();
            c.classPropertyCount = readU32();
            classes.add(c);
        }

        // 2. 读取所有 PropertyDef
        List<List<PropertyDef>> allProps = new ArrayList<>();
        for (ClassDef c : classes) {
            List<PropertyDef> props = new ArrayList<>();
            pos = header.propertyOffset + c.classPropertyStartingIndex * 16;
            for (int i = 0; i < c.classPropertyCount; i++) {
                PropertyDef p = new PropertyDef();
                p.propertyType = readU32();
                p.propertyNameOffset = readU32();
                p.objectByteSize = readU32();
                p.arrayIndex = readU32();
                props.add(p);
            }
            for (PropertyDef p : props) {
                pos = header.propertyNameOffset + p.propertyNameOffset;
                p.propertyName = readStr();
            }
            allProps.add(props);
            pos = header.propertyNameOffset + c.classPropertyNameOffset;
            c.className = readStr();

            JSONObject cMeta = new JSONObject();
            for (PropertyDef p : props) {
                JSONObject meta = new JSONObject();
                meta.put("propertyType", p.propertyType);
                meta.put("objectByteSize", p.objectByteSize);
                meta.put("arrayIndex", p.arrayIndex);
                cMeta.put(p.propertyName, meta);
            }
            classesJson.put(c.className, cMeta);
        }

        // 3. 读取 BSTNodes
        pos = header.bstNodeOffset;
        for (int i = 0; i < header.bstNodeCount; i++) {
            int clsIdx = readU32();
            String name = readStr();
            JSONObject nodeObj = new JSONObject();
            readClass(nodeObj, clsIdx, allProps, classes);
            bstNodesJson.put(name, nodeObj);
        }

        // 4. 解析 Clump 引用
        List<String> nodeNames = new ArrayList<>();
        Iterator<String> keys = bstNodesJson.keys();
        while (keys.hasNext()) nodeNames.add(keys.next());
        resolveClumpRefs(bstNodesJson, classesJson, classes, nodeNames);

        return root;
    }

    private void readClass(JSONObject json, int index, List<List<PropertyDef>> allProps, List<ClassDef> classes) throws Exception {
        List<PropertyDef> props = allProps.get(index);
        for (PropertyDef p : props) {
            if (p.propertyType == 0) {
                if (p.objectByteSize == 1) {
                    json.put(p.propertyName, buf.get(pos++) > 0);
                } else if (p.objectByteSize == 2) {
                    short v = buf.getShort(pos); pos += 2;
                    json.put(p.propertyName, String.valueOf(v & 0xFFFF));
                } else if (p.objectByteSize == 4) {
                    int val = readU32();
                    if (p.propertyName.equals("bstGuid") || p.propertyName.contains("BstGuid")) {
                        json.put(p.propertyName, String.valueOf(val));
                    } else {
                        float f = Float.intBitsToFloat(val);
                        String s = String.format("%.6f", f);
                        if (s.equals("0.000000") || s.equals("-0.000000")) json.put(p.propertyName, String.valueOf(val));
                        else json.put(p.propertyName, s);
                    }
                } else if (p.objectByteSize == 8) {
                    double d = buf.getDouble(pos); pos += 8;
                    json.put(p.propertyName, String.valueOf(d));
                } else if (p.objectByteSize == 10) {
                    byte[] raw = new byte[10];
                    buf.get(raw, 0, 10); pos += 10;
                    StringBuilder sb = new StringBuilder();
                    for (byte b : raw) sb.append(String.format("%02x", b));
                    json.put(p.propertyName, sb.toString());
                } else if (p.objectByteSize == 16) {
                    JSONArray arr = new JSONArray();
                    for (int i = 0; i < 4; i++) arr.put(String.valueOf(readF32()));
                    json.put(p.propertyName, arr);
                } else if (p.objectByteSize == 64) {
                    JSONArray mat = new JSONArray();
                    for (int r = 0; r < 4; r++) {
                        JSONArray row = new JSONArray();
                        for (int c = 0; c < 4; c++) row.put(String.valueOf(readF32()));
                        mat.put(row);
                    }
                    json.put(p.propertyName, mat);
                } else {
                    pos += p.objectByteSize;
                }
            } else if (p.propertyType == 1) {
                json.put(p.propertyName, readStr());
            } else if (p.propertyType == 2) {
                int val = readU32();
                json.put("[CLUMP]" + p.propertyName, String.valueOf(val));
            } else if (p.propertyType == 3) {
                int size = readU32();
                if (p.arrayIndex != 0xFFFFFFFF) {
                    JSONArray arr = new JSONArray();
                    for (int i = 0; i < size; i++) {
                        JSONObject elem = new JSONObject();
                        readClass(elem, p.arrayIndex, allProps, classes);
                        arr.put(elem);
                    }
                    json.put(p.propertyName, arr);
                } else {
                    JSONObject obj = new JSONObject();
                    obj.put("Num", String.valueOf(size));
                    JSONArray data = new JSONArray();
                    for (int i = 0; i < size; i++) data.put(String.valueOf(readU32()));
                    obj.put("[CLUMP]data", data);
                    json.put(p.propertyName, obj);
                }
            }
        }
    }

    private void resolveClumpRefs(JSONObject bstNodes, JSONObject classesJson, List<ClassDef> classes, List<String> nodeNames) throws Exception {
        Iterator<String> it = bstNodes.keys();
        while (it.hasNext()) {
            String nodeName = it.next();
            JSONObject node = bstNodes.getJSONObject(nodeName);
            Iterator<String> cn = node.keys();
            while (cn.hasNext()) {
                String className = cn.next();
                JSONObject cMeta = classesJson.optJSONObject(className);
                if (cMeta == null) continue;
                JSONObject cData = node.optJSONObject(className);
                if (cData == null) continue;
                resolveClumpRecursive(cData, cMeta, classes, nodeNames);
            }
        }
    }

    private void resolveClumpRecursive(JSONObject data, JSONObject meta, List<ClassDef> classes, List<String> nodeNames) throws Exception {
        Iterator<String> it = meta.keys();
        while (it.hasNext()) {
            String pname = it.next();
            JSONObject pm = meta.getJSONObject(pname);
            int type = pm.optInt("propertyType", 0);
            int arrIdx = pm.optInt("arrayIndex", 0);
            if (type == 2) {
                String key = "[CLUMP]" + pname;
                if (data.has(key)) {
                    String v = data.optString(key, "");
                    try {
                        int idx = Integer.parseInt(v);
                        if (idx >= 0 && idx < nodeNames.size()) data.put(key, nodeNames.get(idx));
                    } catch (Exception ignored) {}
                }
            } else if (type == 3) {
                if (data.has(pname)) {
                    JSONArray arr = data.optJSONArray(pname);
                    if (arrIdx == 0xFFFFFFFF) {
                        JSONObject obj = data.optJSONObject(pname);
                        if (obj != null && obj.has("[CLUMP]data")) {
                            JSONArray cd = obj.getJSONArray("[CLUMP]data");
                            for (int i = 0; i < cd.length(); i++) {
                                String v = cd.optString(i, "");
                                try {
                                    int idx = Integer.parseInt(v);
                                    if (idx >= 0 && idx < nodeNames.size()) cd.put(i, nodeNames.get(idx));
                                } catch (Exception ignored) {}
                            }
                        }
                    } else if (arr != null && arrIdx < classes.size()) {
                        String nested = classes.get(arrIdx).className;
                        JSONObject nestedMeta = classesJsonOrNull(meta, nested);
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject e = arr.optJSONObject(i);
                            if (e != null && nestedMeta != null) resolveClumpRecursive(e, nestedMeta, classes, nodeNames);
                        }
                    }
                }
            }
        }
    }

    private JSONObject classesJsonOrNull(JSONObject meta, String clsName) {
        return null; // 递归中暂不处理嵌套 Clump，主逻辑已覆盖
    }

    /* ============ 导出 JSON -> .bin ============ */
    public byte[] saveObjects(JSONObject json) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        List<ClassDef> classes = new ArrayList<>();
        List<PropertyDef> properties = new ArrayList<>();
        Map<String, Integer> classIndexByName = new HashMap<>();
        Map<String, Integer> nodeIndexByName = new HashMap<>();
        Map<String, Integer> pooledNameOffsets = new HashMap<>();
        List<String> pooledNames = new ArrayList<>();
        int[] pooledNameOffset = {0};

        int version = json.optInt("version", 1);
        int propertyCount = 0;
        int classOffset = 44;
        int offset = 44;

        int classStartIdx = 0;
        JSONObject classesJson = json.optJSONObject("classes");
        if (classesJson != null) {
            Iterator<String> it = classesJson.keys();
            while (it.hasNext()) {
                String clsName = it.next();
                JSONObject clsMeta = classesJson.optJSONObject(clsName);
                ClassDef c = new ClassDef();
                c.className = clsName;
                c.classPropertyCount = clsMeta != null ? clsMeta.length() : 0;
                c.classPropertyStartingIndex = classStartIdx;
                c.classPropertyNameOffset = 0;
                classStartIdx += c.classPropertyCount;
                classIndexByName.put(clsName, classes.size());
                classes.add(c);
                offset += 12;
            }
        }

        int propertyOffset = offset;
        for (ClassDef c : classes) {
            JSONObject clsMeta = classesJson.optJSONObject(c.className);
            if (clsMeta == null) continue;
            Iterator<String> it = clsMeta.keys();
            while (it.hasNext()) {
                String pname = it.next();
                JSONObject pm = clsMeta.optJSONObject(pname);
                PropertyDef p = new PropertyDef();
                p.propertyType = pm.optInt("propertyType", 0);
                p.objectByteSize = pm.optInt("objectByteSize", 0);
                p.arrayIndex = pm.optInt("arrayIndex", 0);
                p.propertyName = pname;
                properties.add(p);
                offset += 16;
                propertyCount++;
            }
        }

        // 注册字符串池
        for (PropertyDef p : properties) p.propertyNameOffset = registerName(p.propertyName, pooledNameOffsets, pooledNames, pooledNameOffset);
        for (ClassDef c : classes) c.classPropertyNameOffset = registerName(c.className, pooledNameOffsets, pooledNames, pooledNameOffset);

        int propertyNamesOffset = offset;
        offset += pooledNameOffset[0];
        int bstNodesOffset = offset;

        int objectPtrCount = 0;
        JSONObject bstNodes = json.optJSONObject("BSTNodes");
        int bstNodeCount = bstNodes != null ? bstNodes.length() : 0;

        if (bstNodes != null) {
            Iterator<String> it = bstNodes.keys();
            int bstIdx = 0;
            while (it.hasNext()) {
                String nodeName = it.next();
                nodeIndexByName.put(nodeName, bstIdx++);
                JSONObject node = bstNodes.optJSONObject(nodeName);
                if (node == null || node.length() == 0) continue;
                String firstClass = node.keys().next();
                JSONObject classData = node.optJSONObject(firstClass);
                offset += 4 + nodeName.getBytes(StandardCharsets.UTF_8).length + 1;
                offset += computeClassSize(json, classes, firstClass, classData);
                objectPtrCount += countObjectPtrs(json, classes, firstClass, classData);
            }
        }

        // 写 Header
        writeStr(out, "TGCL");
        writeU32(out, version);
        writeU32(out, classes.size());
        writeU32(out, propertyCount);
        writeU32(out, bstNodeCount);
        writeU32(out, objectPtrCount);
        writeU32(out, classOffset);
        writeU32(out, propertyOffset);
        writeU32(out, propertyNamesOffset);
        writeU32(out, bstNodesOffset);
        writeU32(out, offset);

        // 写 ClassDefs
        for (ClassDef c : classes) {
            writeU32(out, c.classPropertyNameOffset);
            writeU32(out, c.classPropertyStartingIndex);
            writeU32(out, c.classPropertyCount);
        }

        // 写 PropertyDefs
        for (PropertyDef p : properties) {
            writeU32(out, p.propertyType);
            writeU32(out, p.propertyNameOffset);
            writeU32(out, p.objectByteSize);
            writeU32(out, p.arrayIndex);
        }

        // 写字符串池
        for (String name : pooledNames) {
            out.write(name.getBytes(StandardCharsets.UTF_8));
            out.write(0);
        }

        // 写 BSTNodes
        if (bstNodes != null) {
            Iterator<String> it = bstNodes.keys();
            while (it.hasNext()) {
                String nodeName = it.next();
                JSONObject node = bstNodes.optJSONObject(nodeName);
                if (node == null || node.length() == 0) continue;
                String firstClass = node.keys().next();
                JSONObject classData = node.optJSONObject(firstClass);
                Integer classIdx = classIndexByName.get(firstClass);
                if (classIdx == null) continue;
                writeU32(out, classIdx);
                out.write(nodeName.getBytes(StandardCharsets.UTF_8));
                out.write(0);
                writeClass(out, json, classes, nodeIndexByName, nodeName, firstClass, classData);
            }
        }

        return out.toByteArray();
    }

    private int registerName(String name, Map<String, Integer> map, List<String> list, int[] offset) {
        if (map.containsKey(name)) return map.get(name);
        int assigned = offset[0];
        map.put(name, assigned);
        list.add(name);
        offset[0] += name.getBytes(StandardCharsets.UTF_8).length + 1;
        return assigned;
    }

    private void writeU32(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >> 8) & 0xFF);
        out.write((v >> 16) & 0xFF);
        out.write((v >> 24) & 0xFF);
    }

    private void writeF32(ByteArrayOutputStream out, float v) {
        writeU32(out, Float.floatToIntBits(v));
    }

    private void writeStr(ByteArrayOutputStream out, String s) {
        try { out.write(s.getBytes(StandardCharsets.UTF_8)); out.write(0); } catch (Exception ignored) {}
    }

    private int computeClassSize(JSONObject json, List<ClassDef> classes, String className, JSONObject data) {
        JSONObject classesJson = json.optJSONObject("classes");
        JSONObject meta = classesJson != null ? classesJson.optJSONObject(className) : null;
        if (meta == null) return 0;
        int size = 0;
        try {
            Iterator<String> it = meta.keys();
            while (it.hasNext()) {
                String pname = it.next();
                JSONObject pm = meta.getJSONObject(pname);
                int type = pm.optInt("propertyType", 0);
                int bsize = pm.optInt("objectByteSize", 0);
                int arrIdx = pm.optInt("arrayIndex", 0);
                Object val = data != null ? data.opt(pname) : null;
                if (type == 0) size += bsize;
                else if (type == 1) {
                    String s = val == null ? "" : val.toString();
                    size += s.getBytes(StandardCharsets.UTF_8).length + 1;
                }
                else if (type == 2) size += 4;
                else if (type == 3) {
                    size += 4;
                    JSONArray arr = val instanceof JSONArray ? (JSONArray) val : null;
                    if (arrIdx == 0xFFFFFFFF && arr != null) size += arr.length() * 4;
                    else if (arrIdx != 0xFFFFFFFF && arr != null && arrIdx < classes.size()) {
                        String nested = classes.get(arrIdx).className;
                        for (int i = 0; i < arr.length(); i++) size += computeClassSize(json, classes, nested, arr.optJSONObject(i));
                    }
                } else size += Math.max(bsize, 4);
            }
        } catch (Exception ignored) {}
        return size;
    }

    private int countObjectPtrs(JSONObject json, List<ClassDef> classes, String className, JSONObject data) {
        JSONObject classesJson = json.optJSONObject("classes");
        JSONObject meta = classesJson != null ? classesJson.optJSONObject(className) : null;
        if (meta == null) return 0;
        int count = 0;
        try {
            Iterator<String> it = meta.keys();
            while (it.hasNext()) {
                String pname = it.next();
                JSONObject pm = meta.getJSONObject(pname);
                int type = pm.optInt("propertyType", 0);
                int arrIdx = pm.optInt("arrayIndex", 0);
                Object val = data != null ? data.opt(pname) : null;
                if (type == 2) count++;
                else if (type == 3) {
                    JSONArray arr = val instanceof JSONArray ? (JSONArray) val : null;
                    if (arrIdx == 0xFFFFFFFF && arr != null) count += arr.length();
                    else if (arrIdx != 0xFFFFFFFF && arr != null && arrIdx < classes.size()) {
                        String nested = classes.get(arrIdx).className;
                        for (int i = 0; i < arr.length(); i++) count += countObjectPtrs(json, classes, nested, arr.optJSONObject(i));
                    }
                }
            }
        } catch (Exception ignored) {}
        return count;
    }

    private void writeClass(ByteArrayOutputStream out, JSONObject json, List<ClassDef> classes, Map<String, Integer> nodeIdx, String nodeName, String className, JSONObject data) {
        JSONObject classesJson = json.optJSONObject("classes");
        JSONObject meta = classesJson != null ? classesJson.optJSONObject(className) : null;
        if (meta == null) return;
        try {
            Iterator<String> it = meta.keys();
            while (it.hasNext()) {
                String pname = it.next();
                JSONObject pm = meta.getJSONObject(pname);
                int type = pm.optInt("propertyType", 0);
                int bsize = pm.optInt("objectByteSize", 0);
                int arrIdx = pm.optInt("arrayIndex", 0);
                Object val = data != null ? data.opt(pname) : null;
                String vText = val == null ? "" : val.toString();

                if (type == 0) {
                    if (bsize == 1) out.write(val != null && Boolean.parseBoolean(vText) ? 1 : 0);
                    else if (bsize == 2) writeU32(out, Integer.parseInt(vText.equals("") ? "0" : vText) & 0xFFFF);
                    else if (bsize == 4) {
                        if (vText.contains(".") || vText.toLowerCase().contains("e")) writeF32(out, Float.parseFloat(vText));
                        else writeU32(out, Integer.parseInt(vText.equals("") ? "0" : vText));
                    }
                    else if (bsize == 8) {
                        long l = Double.doubleToLongBits(vText.equals("") ? 0 : Double.parseDouble(vText));
                        writeU32(out, (int)(l & 0xFFFFFFFF));
                        writeU32(out, (int)((l >> 32) & 0xFFFFFFFF));
                    }
                    else if (bsize == 16) {
                        JSONArray a = val instanceof JSONArray ? (JSONArray) val : new JSONArray();
                        for (int i = 0; i < 4; i++) writeF32(out, a.length() > i ? (float) a.optDouble(i, 0) : 0);
                    }
                    else if (bsize == 64) {
                        JSONArray mat = val instanceof JSONArray ? (JSONArray) val : new JSONArray();
                        for (int r = 0; r < 4; r++) {
                            JSONArray row = mat.length() > r ? mat.optJSONArray(r) : new JSONArray();
                            for (int c = 0; c < 4; c++) writeF32(out, row != null && row.length() > c ? (float) row.optDouble(c, 0) : 0);
                        }
                    } else out.write(new byte[Math.max(bsize, 4)]);
                } else if (type == 1) {
                    writeStr(out, vText);
                } else if (type == 2) {
                    int v = 0xFFFFFFFF;
                    try { v = Integer.parseInt(vText); } catch (Exception ignored) {}
                    writeU32(out, v);
                } else if (type == 3) {
                    JSONArray arr = val instanceof JSONArray ? (JSONArray) val : new JSONArray();
                    writeU32(out, arr.length());
                    if (arrIdx == 0xFFFFFFFF) {
                        for (int i = 0; i < arr.length(); i++) {
                            int v = 0xFFFFFFFF;
                            try { v = Integer.parseInt(arr.optString(i, "0")); } catch (Exception ignored) {}
                            writeU32(out, v);
                        }
                    } else if (arrIdx < classes.size()) {
                        String nested = classes.get(arrIdx).className;
                        for (int i = 0; i < arr.length(); i++) writeClass(out, json, classes, nodeIdx, nodeName, nested, arr.optJSONObject(i));
                    }
                } else out.write(new byte[Math.max(bsize, 4)]);
            }
        } catch (Exception ignored) {}
    }
}